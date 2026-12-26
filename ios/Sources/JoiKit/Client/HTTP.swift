import Foundation

/// One HTTP call, so that tests have none of the network.
public protocol HTTPTransport: Sendable {
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse)
    /// A call whose answer is written to a file (the caller owns the file) instead of held in memory: a model is hundreds of megabytes.
    func download(_ request: URLRequest) async throws -> (URL, HTTPURLResponse)
    /// A call whose body is read from a file (never held in memory whole): an image of the user.
    func upload(_ request: URLRequest, file: URL) async throws -> (Data, HTTPURLResponse)
    /// A call whose answer comes as it is written (server-sent events): the pieces as they arrive.
    func stream(_ request: URLRequest) async throws -> (AsyncThrowingStream<Data, any Error>, HTTPURLResponse)
}

extension HTTPTransport {
    /// For a transport that has no files (a fake): the answer, written to one.
    public func download(_ request: URLRequest) async throws -> (URL, HTTPURLResponse) {
        let (data, response) = try await send(request)
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".download")
        try data.write(to: file)
        return (file, response)
    }

    /// For a transport that has no files (a fake): the file as the body.
    public func upload(_ request: URLRequest, file: URL) async throws -> (Data, HTTPURLResponse) {
        var copy = request
        copy.httpBody = try Data(contentsOf: file)
        return try await send(copy)
    }

    /// For a transport that has no streams (a fake): the answer in one piece.
    public func stream(_ request: URLRequest) async throws -> (AsyncThrowingStream<Data, any Error>, HTTPURLResponse) {
        let (data, response) = try await send(request)
        return (AsyncThrowingStream { continuation in
            continuation.yield(data)
            continuation.finish()
        }, response)
    }
}

public struct URLSessionTransport: HTTPTransport {
    private let session: URLSession

    public init(session: URLSession = URLSession(configuration: .ephemeral)) {
        self.session = session
    }

    public func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let (data, response) = try await session.data(for: request, delegate: RedirectKeeper(original: request))
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (data, http)
    }

    public func upload(_ request: URLRequest, file: URL) async throws -> (Data, HTTPURLResponse) {
        let (data, response) = try await session.upload(for: request, fromFile: file, delegate: RedirectKeeper(original: request))
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (data, http)
    }

    public func download(_ request: URLRequest) async throws -> (URL, HTTPURLResponse) {
        let (file, response) = try await session.download(for: request, delegate: RedirectKeeper(original: request))
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        return (file, http)
    }
}

extension URLSessionTransport {
    public func stream(_ request: URLRequest) async throws -> (AsyncThrowingStream<Data, any Error>, HTTPURLResponse) {
        let receiver = StreamReceiver(original: request)
        let task = session.dataTask(with: request)
        task.delegate = receiver
        let pieces = AsyncThrowingStream<Data, any Error> { continuation in
            receiver.continuation = continuation
            continuation.onTermination = { _ in task.cancel() }
        }
        let response = try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { waiting in
                receiver.waiting = waiting
                task.resume()
            }
        } onCancel: {
            task.cancel()
        }
        return (pieces, response)
    }
}

/// Gives the pieces of an answer on as URLSession delivers them. All of it happens on the queue of the session's delegate, once the task runs.
private final class StreamReceiver: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let original: URLRequest
    var continuation: AsyncThrowingStream<Data, any Error>.Continuation?
    var waiting: CheckedContinuation<HTTPURLResponse, any Error>?

    init(original: URLRequest) {
        self.original = original
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse) async -> URLSession.ResponseDisposition {
        let waiting = waiting
        self.waiting = nil
        guard let http = response as? HTTPURLResponse else {
            waiting?.resume(throwing: URLError(.badServerResponse))
            return .cancel
        }
        waiting?.resume(returning: http)
        return .allow
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        continuation?.yield(data)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
        waiting?.resume(throwing: error ?? URLError(.badServerResponse))
        waiting = nil
        continuation?.finish(throwing: error)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest) async -> URLRequest? {
        RedirectKeeper.follow(original, to: request)
    }
}

/// Follows a redirect with the same request: URLSession turns a POST into a GET without its body on a 301 or 302, so a
/// server address that redirects (`http://` to `https://` at a reverse proxy, a missing slash) broke the login and the
/// pairing (the server answered "Use POST"). The credentials go along only to the same host. An upload keeps its file:
/// an upload task sends its file whatever the request's body.
final class RedirectKeeper: NSObject, URLSessionTaskDelegate, Sendable {
    private let original: URLRequest

    init(original: URLRequest) {
        self.original = original
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest) async -> URLRequest? {
        Self.follow(original, to: request)
    }

    /// The original request sent to the redirect's address.
    static func follow(_ original: URLRequest, to redirected: URLRequest) -> URLRequest {
        guard let url = redirected.url else { return redirected }
        var request = original
        request.url = url
        if url.host?.lowercased() != original.url?.host?.lowercased() {
            request.setValue(nil, forHTTPHeaderField: "Authorization")
        }
        return request
    }
}

/// The server answered with an error: `code` is the API's (`not_found`, `no_body`...) or OAuth's (`authorization_pending`...), else `http_<status>`.
public struct ServerError: Error, Equatable, CustomStringConvertible, Sendable {
    public let status: Int
    public let code: String
    public let message: String

    public init(status: Int, code: String, message: String) {
        self.status = status
        self.code = code
        self.message = message
    }

    public var description: String { "\(status) \(code): \(message)" }
}
