import Foundation

/// The HTTP API of a server on joi-core and the pairing (the OAuth device grant, RFC 8628). An application adds its own calls with `get`,
/// `call`, `upload`, `file` and `events`.
///
/// Calls need no more than the server's address and where to keep the credentials. An OAuth access token that ends is made again
/// from the refresh token before a call, and after a 401; there is **one refresh at a time** (a second one would use up the refresh
/// token the first one already replaced, which ends the pairing).
public actor ServerClient {
    public let server: URL
    private let store: CredentialStore
    private let transport: HTTPTransport
    private let clientID: String
    private let clientName: String
    private let decoder = JoiJSON.makeDecoder()
    private let encoder = JoiJSON.makeEncoder()
    private var refreshing: Task<Void, Error>?
    private let now: @Sendable () -> Date
    /// - Parameters:
    ///   - server: its address (`https://joi.example.com`), without the path of the API.
    ///   - clientID: what the server lists the device under (the OAuth `client_id`).
    ///   - clientName: what the user sees when they approve it (`Joi on an iPhone`).
    public init(server: URL, store: CredentialStore, transport: HTTPTransport = URLSessionTransport(), clientID: String,
                clientName: String, now: @escaping @Sendable () -> Date = { Date() }) {
        self.server = server
        self.store = store
        self.transport = transport
        self.clientID = clientID
        self.clientName = clientName
        self.now = now
    }

    // MARK: the calls

    /// What the server is and how to authenticate (needs no credentials).
    public func info() async throws -> ServerInfo {
        try await get(JoiProtocolInfo.api, authorized: false)
    }

    public func me() async throws -> Me {
        try await get(JoiProtocolInfo.api + "/me")
    }

    public func jois() async throws -> JoiList {
        try await get(JoiProtocolInfo.api + "/jois")
    }

    public func joi(_ id: String) async throws -> JoiInfo {
        try await get(JoiProtocolInfo.api + "/jois/" + escaped(id))
    }

    /// The body she is in, nil for none.
    public func body(_ joi: String) async throws -> BodyInfo? {
        do {
            return try await get(JoiProtocolInfo.api + "/jois/" + escaped(joi) + "/body")
        } catch let error as ServerError where error.status == 404 && error.code == "no_body" {
            return nil
        }
    }

    /// An image of the user for her (since 1.11), streamed from `file`; the server reads it by its content (PNG, JPEG, GIF, BMP, WebP),
    /// turns it upright and scales it down. The id in the answer goes into `ChatRequest.images` or `Say.images`. 413 / 400 `bad_image`
    /// when it is too large or no image.
    public func uploadImage(_ joi: String, file: URL) async throws -> ImageUpload {
        try await upload(JoiProtocolInfo.api + "/jois/" + escaped(joi) + "/images", file: file)
    }

    /// A call whose body is the file, streamed from the disk.
    public func upload<T: Decodable & Sendable>(_ path: String, file: URL) async throws -> T {
        let used = try await authorization()
        var (data, response) = try await sendFile(path, file: file, authorization: used)
        if response.statusCode == 401, try await refreshAfter(used) {
            (data, response) = try await sendFile(path, file: file, authorization: store.load().authorization)
        }
        guard (200..<300).contains(response.statusCode) else { throw apiError(data, response) }
        return try decoder.decode(T.self, from: data)
    }

    private func sendFile(_ path: String, file: URL, authorization: String?) async throws -> (Data, HTTPURLResponse) {
        // a photo takes longer than a call of JSON
        var request = URLRequest(url: url(path), timeoutInterval: 120)
        request.httpMethod = "POST"
        if let authorization { request.setValue(authorization, forHTTPHeaderField: "Authorization") }
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        return try await transport.upload(request, file: file)
    }

    // MARK: files

    /// A file the server offers (her `.joim`, her `.joia`), kept in `cache` under its SHA-256 (`<hash>.joim`): the one that is there
    /// already is not downloaded again. The download goes to a file (never memory) and is checked against the hash before it is kept.
    public func download(_ file: Download, into cache: URL) async throws -> URL {
        let hash = file.sha256.lowercased()
        guard hash.count == 64, hash.allSatisfy(\.isHexDigit) else {
            // it names a file of the cache: anything but a hash could lead out of it
            throw ServerError(status: 0, code: "bad_hash", message: "The server gave no SHA-256 for \(file.url)")
        }
        let name = URL(string: file.url)?.lastPathComponent.filter { $0.isLetter && $0.isLowercase } ?? ""
        let target = cache.appendingPathComponent(hash + "." + (name.isEmpty ? "bin" : name))
        let fm = FileManager.default
        if let size = (try? fm.attributesOfItem(atPath: target.path))?[.size] as? Int, size == file.size {
            return target
        }
        try fm.createDirectory(at: cache, withIntermediateDirectories: true)
        // the server names a file by the address it was reached at: here only its path and query count
        guard let parts = URLComponents(string: file.url) else { throw ServerError(status: 0, code: "bad_url", message: "Not an address: \(file.url)") }
        let path = parts.percentEncodedPath + (parts.percentEncodedQuery.map { "?" + $0 } ?? "")
        let used = try await authorization()
        var (temp, response) = try await fetch(path, authorization: used)
        if response.statusCode == 401, try await refreshAfter(used) {
            try? fm.removeItem(at: temp)
            (temp, response) = try await fetch(path, authorization: store.load().authorization)
        }
        defer { try? fm.removeItem(at: temp) }
        guard response.statusCode == 200 else {
            throw apiError((try? Data(contentsOf: temp, options: .mappedIfSafe).prefix(4096)).map { Data($0) } ?? Data(), response)
        }
        guard try FileHash.sha256(of: temp) == hash else {
            throw ServerError(status: 0, code: "bad_hash", message: "The file of \(file.url) is not what the server said")
        }
        try? fm.removeItem(at: target)
        try fm.moveItem(at: temp, to: target)
        return target
    }

    /// A file of the server, downloaded to `target` (replaced when it is there); never held in memory.
    public func file(_ path: String, to target: URL) async throws {
        let fm = FileManager.default
        let used = try await authorization()
        var (temp, response) = try await fetch(path, authorization: used)
        if response.statusCode == 401, try await refreshAfter(used) {
            try? fm.removeItem(at: temp)
            (temp, response) = try await fetch(path, authorization: store.load().authorization)
        }
        defer { try? fm.removeItem(at: temp) }
        guard response.statusCode == 200 else {
            throw apiError((try? Data(contentsOf: temp, options: .mappedIfSafe).prefix(4096)).map { Data($0) } ?? Data(), response)
        }
        try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? fm.removeItem(at: target)
        try fm.moveItem(at: temp, to: target)
    }

    /// The server-sent events of a path, until the server or the reader ends them. The server writes something every 15 seconds; a
    /// connection that is silent for longer is given up with an error.
    public func events(_ path: String) async throws -> AsyncThrowingStream<ServerEvent, any Error> {
        let used = try await authorization()
        var (pieces, response) = try await transport.stream(eventRequest(path, used))
        if response.statusCode == 401, try await refreshAfter(used) {
            (pieces, response) = try await transport.stream(eventRequest(path, store.load().authorization))
        }
        guard response.statusCode == 200 else {
            var data = Data()
            for try await piece in pieces { data.append(piece) }
            throw apiError(data, response)
        }
        let source = pieces
        return AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    var parser = EventParser()
                    for try await piece in source {
                        for event in parser.feed(piece) { continuation.yield(event) }
                    }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    private func eventRequest(_ path: String, _ authorization: String?) -> URLRequest {
        var request = URLRequest(url: url(path), timeoutInterval: 45)
        if let authorization { request.setValue(authorization, forHTTPHeaderField: "Authorization") }
        request.setValue(JoiProtocolInfo.eventStream, forHTTPHeaderField: "Accept")
        return request
    }

    /// A file's name to keep: no folders or control characters, no leading dots, never empty.
    public static func safeName(_ name: String) -> String {
        var clean = String(name.map { $0.isNewline || "/\\:".contains($0) || ($0.asciiValue.map { $0 < 32 } ?? false) ? "_" : $0 })
            .trimmingCharacters(in: .whitespaces)
        while clean.hasPrefix(".") { clean.removeFirst() }
        return clean.isEmpty ? "file" : String(clean.suffix(200))
    }

    private func fetch(_ path: String, authorization: String?) async throws -> (URL, HTTPURLResponse) {
        var request = URLRequest(url: url(path), timeoutInterval: 120)
        if let authorization { request.setValue(authorization, forHTTPHeaderField: "Authorization") }
        return try await transport.download(request)
    }

    // MARK: credentials

    /// The `Authorization` header now, after making an access token that ends again; nil for none.
    public func authorization() async throws -> String? {
        let credentials = store.load()
        if credentials.token == nil, credentials.refreshToken != nil,
           credentials.accessToken == nil || now() > (credentials.accessExpires ?? .distantPast).addingTimeInterval(-60) {
            try await refresh()
        }
        return store.load().authorization
    }

    /// Whether the app has credentials (it is paired, or has a token).
    public var signedIn: Bool {
        store.load().authorization != nil
    }

    /// Forgets the credentials (the user signs out; the server keeps the device listed until they revoke it).
    public func signOut() {
        store.save(Credentials())
    }

    // MARK: pairing

    /// Asks for a code the user approves in the server's UI (User Settings → Access → Connect a device, or the link it shows).
    ///
    /// - Parameter offer: the pairing offer of a QR code the server's screen showed (Pair a phone): that screen approves the device
    ///   by itself, so no code is typed.
    public func startDeviceGrant(offer: String? = nil) async throws -> DeviceAuthorization {
        var form = ["client_id": clientID, "client_name": clientName]
        if let offer { form["pairing_offer"] = offer }
        let (data, response) = try await post(AuthProtocolInfo.deviceAuthorization, form)
        guard response.statusCode == 200 else { throw oauthError(data, response) }
        return try decoder.decode(DeviceAuthorization.self, from: data)
    }

    /// Asks once whether the user approved the code: true when the tokens are kept, false while it waits (`authorization_pending`,
    /// `slow_down`); a refused or expired code throws.
    public func pollDeviceGrant(_ deviceCode: String) async throws -> Bool {
        let (data, response) = try await post(AuthProtocolInfo.token, [
            "grant_type": AuthProtocolInfo.deviceCodeGrant, "device_code": deviceCode, "client_id": clientID,
        ])
        if response.statusCode == 200 {
            try keep(try decoder.decode(TokenResponse.self, from: data))
            return true
        }
        let error = oauthError(data, response)
        if error.code == "authorization_pending" || error.code == "slow_down" {
            return false
        }
        throw error
    }

    /// Polls as often as the server wants (`interval`, longer after `slow_down`) until the user approves or the code ends. Cancel the task to stop.
    ///
    /// - Parameter askAtOnce: asks before the first wait too (a pairing offer: the server approves it as soon as its screen sees the device).
    public func waitForApproval(_ grant: DeviceAuthorization, askAtOnce: Bool = false) async throws {
        var interval = max(1, grant.interval)
        let end = now().addingTimeInterval(TimeInterval(grant.expiresIn))
        var first = askAtOnce
        while now() < end {
            if first { first = false } else { try await Task.sleep(for: .seconds(interval)) }
            do {
                if try await pollDeviceGrant(grant.deviceCode) { return }
            } catch let error as ServerError where error.code == "slow_down" {
                interval += 5
            }
        }
        throw ServerError(status: 400, code: "expired_token", message: "The code was not approved in time")
    }

    // MARK: the machinery

    private var trimmedPath: String {
        var path = server.path
        while path.hasSuffix("/") { path.removeLast() }
        return path
    }

    private func url(_ path: String) -> URL {
        // the server's own path (a reverse proxy under /joi) comes first
        URL(string: server.absoluteString.trimmingSlashes + path)!
    }

    /// A part of a path or a value of a query, as it stands in an address.
    public nonisolated func escaped(_ part: String) -> String {
        part.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(CharacterSet(charactersIn: "/?&=#+"))) ?? part
    }

    public func get<T: Decodable & Sendable>(_ path: String, authorized: Bool = true) async throws -> T {
        try await call("GET", path, body: EmptyBody?.none, authorized: authorized)
    }

    /// A call without a body.
    public func call<T: Decodable & Sendable>(_ method: String, _ path: String) async throws -> T {
        try await call(method, path, body: EmptyBody?.none)
    }

    public func call<T: Decodable & Sendable, B: Encodable & Sendable>(_ method: String, _ path: String, body: B?, authorized: Bool = true) async throws -> T {
        // an access token that ended is made again before the call, not after its 401
        let used = authorized ? try await authorization() : nil
        var (data, response) = try await exchange(method, path, body: body, authorization: used)
        if response.statusCode == 401, authorized, try await refreshAfter(used) {
            (data, response) = try await exchange(method, path, body: body, authorization: store.load().authorization)
        }
        guard (200..<300).contains(response.statusCode) else { throw apiError(data, response) }
        return try decoder.decode(T.self, from: data)
    }

    private func exchange<B: Encodable>(_ method: String, _ path: String, body: B?, authorization: String?) async throws -> (Data, HTTPURLResponse) {
        var request = URLRequest(url: url(path), timeoutInterval: 30)
        request.httpMethod = method
        if let authorization { request.setValue(authorization, forHTTPHeaderField: "Authorization") }
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try encoder.encode(body)
        }
        return try await transport.send(request)
    }

    private func post(_ path: String, _ form: [String: String]) async throws -> (Data, HTTPURLResponse) {
        var request = URLRequest(url: url(path), timeoutInterval: 30)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let unreserved = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))
        request.httpBody = Data(form.sorted { $0.key < $1.key }.map {
            $0.key.addingPercentEncoding(withAllowedCharacters: unreserved)! + "=" + $0.value.addingPercentEncoding(withAllowedCharacters: unreserved)!
        }.joined(separator: "&").utf8)
        return try await transport.send(request)
    }

    /// After a 401 to a call made with `used`: refreshes, unless another call did meanwhile (the credentials are no longer `used`).
    /// Returns whether to make the call again.
    private func refreshAfter(_ used: String?) async throws -> Bool {
        guard store.load().refreshToken != nil else { return false }
        if store.load().authorization == used {
            try await refresh()
        }
        return true
    }

    /// One refresh at a time: whoever comes while one runs waits for that one.
    private func refresh() async throws {
        if let running = refreshing {
            return try await running.value
        }
        let task = Task { try await self.refreshNow() }
        refreshing = task
        defer { refreshing = nil }
        try await task.value
    }

    private func refreshNow() async throws {
        var credentials = store.load()
        guard let refreshToken = credentials.refreshToken else { return }
        let (data, response) = try await post(AuthProtocolInfo.token, [
            "grant_type": AuthProtocolInfo.refreshTokenGrant, "refresh_token": refreshToken, "client_id": clientID,
        ])
        guard response.statusCode == 200 else {
            // a server or a proxy that is out of order says nothing of the pair
            guard (400..<500).contains(response.statusCode) else { throw oauthError(data, response) }
            // the pair is no longer good: the user pairs the app again
            credentials.accessToken = nil
            credentials.refreshToken = nil
            credentials.accessExpires = nil
            store.save(credentials)
            throw oauthError(data, response)
        }
        try keep(try decoder.decode(TokenResponse.self, from: data))
    }

    private func keep(_ tokens: TokenResponse) throws {
        store.save(Credentials(accessToken: tokens.accessToken, refreshToken: tokens.refreshToken,
                               accessExpires: now().addingTimeInterval(TimeInterval(tokens.expiresIn))))
        // tokens that are not kept are no pairing: say so now, not as a 401 on the next call
        if let failure = store.saveFailure { throw ServerError(status: 0, code: "credentials_not_kept", message: "Pairing worked, but \(failure).") }
    }

    private func apiError(_ data: Data, _ response: HTTPURLResponse) -> ServerError {
        if let error = try? decoder.decode(ApiError.self, from: data) {
            return ServerError(status: response.statusCode, code: error.code, message: error.message)
        }
        return ServerError(status: response.statusCode, code: "http_\(response.statusCode)", message: "HTTP \(response.statusCode)")
    }

    private func oauthError(_ data: Data, _ response: HTTPURLResponse) -> ServerError {
        if let error = try? decoder.decode(OAuthError.self, from: data) {
            return ServerError(status: response.statusCode, code: error.error, message: error.errorDescription ?? "HTTP \(response.statusCode)")
        }
        return ServerError(status: response.statusCode, code: "http_\(response.statusCode)", message: "HTTP \(response.statusCode)")
    }
}

private struct EmptyBody: Encodable {}

private extension String {
    var trimmingSlashes: String {
        var text = self
        while text.hasSuffix("/") { text.removeLast() }
        return text
    }
}
