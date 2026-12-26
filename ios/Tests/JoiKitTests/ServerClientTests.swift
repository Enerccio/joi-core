import Foundation
import Testing
@testable import JoiKit

@Suite struct ServerClientTests {
    let server = URL(string: "https://joi.example.com")!

    private func tokens(_ access: String, _ refresh: String) -> String {
        #"{"access_token":"\#(access)","token_type":"Bearer","expires_in":3600,"refresh_token":"\#(refresh)"}"#
    }

    @Test func aCallCarriesTheTokenAndTheAnswerDecodes() async throws {
        let http = FakeHTTP { _ in (200, #"{"login":"peter","name":"Peter","method":"token"}"#) }
        let client = ServerClient(server: server, store: MemoryCredentialStore(Credentials(token: "joi_abc")), transport: http, clientID: "test", clientName: "Test")
        let me = try await client.me()
        #expect(me.login == "peter")
        #expect(me.method == .token)
        #expect(http.recorded.first?.path == "/api/v1/me")
        #expect(http.recorded.first?.authorization == "Bearer joi_abc")
    }

    @Test func anImageIsUploadedAsTheBodyOfItsFile() async throws {
        let http = FakeHTTP { _ in (200, #"{"id":"i1","mimeType":"image/jpeg","size":3,"width":10,"height":20}"#) }
        let client = ServerClient(server: server, store: MemoryCredentialStore(Credentials(token: "joi_abc")), transport: http, clientID: "test", clientName: "Test")
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".jpg")
        try Data("abc".utf8).write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        let upload = try await client.uploadImage("j 1", file: file)
        #expect(upload.id == "i1" && upload.width == 10 && upload.height == 20)
        let call = http.recorded[0]
        #expect(call.method == "POST" && call.path == "/api/v1/jois/j%201/images")
        #expect(call.authorization == "Bearer joi_abc" && call.contentType == "application/octet-stream")
        #expect(call.body == "abc")
    }

    @Test func anImageTheServerRefusesIsItsError() async throws {
        let http = FakeHTTP { _ in (400, #"{"code":"bad_image","message":"This is not an image the server reads"}"#) }
        let client = ServerClient(server: server, store: MemoryCredentialStore(Credentials(token: "t")), transport: http, clientID: "test", clientName: "Test")
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".jpg")
        try Data("x".utf8).write(to: file)
        defer { try? FileManager.default.removeItem(at: file) }
        await #expect(throws: ServerError(status: 400, code: "bad_image", message: "This is not an image the server reads")) {
            try await client.uploadImage("j1", file: file)
        }
    }

    @Test func infoNeedsNoCredentials() async throws {
        let http = FakeHTTP { _ in (200, #"{"protocol":"1.8","server":"joi-server","version":"0.1.0","auth":{"methods":["none"],"oauth":null}}"#) }
        let client = ServerClient(server: server, store: MemoryCredentialStore(Credentials(token: "joi_abc")), transport: http, clientID: "test", clientName: "Test")
        let info = try await client.info()
        #expect(info.auth.methods == [.noneValue])
        #expect(http.recorded.first?.authorization == nil)
    }

    @Test func anErrorIsTheServersError() async throws {
        let http = FakeHTTP { call in
            call.path.hasSuffix("/body") ? (404, #"{"code":"no_body","message":"She has no body"}"#) : (500, "<html>")
        }
        let client = ServerClient(server: server, store: MemoryCredentialStore(Credentials(token: "t")), transport: http, clientID: "test", clientName: "Test")
        #expect(try await client.body("j1") == nil)
        await #expect(throws: ServerError(status: 500, code: "http_500", message: "HTTP 500")) { try await client.joi("j1") }
    }

    @Test func after401TheRefreshTokenMakesANewPairAndTheCallIsMadeAgain() async throws {
        let store = MemoryCredentialStore(Credentials(accessToken: "old", refreshToken: "r1", accessExpires: Date().addingTimeInterval(3600)))
        let http = FakeHTTP { call in
            if call.path == "/oauth/token" { return (200, #"{"access_token":"new","token_type":"Bearer","expires_in":3600,"refresh_token":"r2"}"#) }
            return call.authorization == "Bearer new" ? (200, #"{"jois":[]}"#) : (401, #"{"code":"unauthorized","message":"no"}"#)
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Test")
        _ = try await client.jois()
        #expect(http.recorded.map(\.path) == ["/api/v1/jois", "/oauth/token", "/api/v1/jois"])
        #expect(http.recorded[1].body == "client_id=test&grant_type=refresh_token&refresh_token=r1")
        #expect(store.load().refreshToken == "r2")
        #expect(store.load().authorization == "Bearer new")
    }

    @Test func anAccessTokenThatEndedIsMadeAgainBeforeTheCall() async throws {
        let store = MemoryCredentialStore(Credentials(accessToken: "old", refreshToken: "r1", accessExpires: Date().addingTimeInterval(10)))
        let http = FakeHTTP { call in
            call.path == "/oauth/token" ? (200, self.tokens("new", "r2")) : (200, #"{"jois":[]}"#)
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Test")
        _ = try await client.jois()
        #expect(http.recorded.map(\.path) == ["/oauth/token", "/api/v1/jois"])
        #expect(http.recorded[1].authorization == "Bearer new")
    }

    @Test func callsMadeTogetherRefreshOnce() async throws {
        let store = MemoryCredentialStore(Credentials(accessToken: "old", refreshToken: "r1", accessExpires: Date().addingTimeInterval(3600)))
        let http = FakeHTTP { call in
            if call.path == "/oauth/token" { return (200, self.tokens("new", "r2")) }
            return call.authorization == "Bearer new" ? (200, #"{"jois":[]}"#) : (401, #"{"code":"unauthorized","message":"no"}"#)
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Test")
        try await withThrowingTaskGroup(of: Void.self) { group in
            for _ in 0..<4 { group.addTask { _ = try await client.jois() } }
            try await group.waitForAll()
        }
        // a second refresh would have used the refresh token the first one replaced
        #expect(http.recorded.filter { $0.path == "/oauth/token" }.count == 1)
    }

    @Test func aRefreshThatFailsEndsThePairing() async throws {
        let store = MemoryCredentialStore(Credentials(accessToken: "old", refreshToken: "r1", accessExpires: Date().addingTimeInterval(3600)))
        let http = FakeHTTP { call in
            call.path == "/oauth/token" ? (400, #"{"error":"invalid_grant","error_description":"Used"}"#) : (401, #"{"code":"unauthorized","message":"no"}"#)
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Test")
        await #expect(throws: ServerError(status: 400, code: "invalid_grant", message: "Used")) { try await client.jois() }
        #expect(store.load().authorization == nil)
        #expect(await !client.signedIn)
    }

    @Test func aServerThatIsAwayForAMomentKeepsThePairing() async throws {
        let store = MemoryCredentialStore(Credentials(accessToken: "old", refreshToken: "r1", accessExpires: .distantPast))
        let client = ServerClient(server: server, store: store, transport: FakeHTTP { _ in (502, "<html>") }, clientID: "test", clientName: "Test")
        await #expect(throws: ServerError.self) { try await client.jois() }
        #expect(store.load().refreshToken == "r1")
    }

    @Test func pairingAsksForACodeAndPollsUntilTheUserApproves() async throws {
        let store = MemoryCredentialStore()
        let polls = Counter()
        let http = FakeHTTP { call in
            if call.path == "/oauth/device_authorization" {
                return (200, #"{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"https://h/?device","verification_uri_complete":"https://h/?device=WDJB-MJHT","expires_in":600,"interval":1}"#)
            }
            return polls.next() < 2 ? (400, #"{"error":"authorization_pending"}"#) : (200, self.tokens("a1", "r1"))
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Joi on a phone")
        let grant = try await client.startDeviceGrant()
        #expect(grant.userCode == "WDJB-MJHT")
        #expect(http.recorded[0].body == "client_id=test&client_name=Joi%20on%20a%20phone")
        #expect(try await client.pollDeviceGrant(grant.deviceCode) == false)
        #expect(try await client.pollDeviceGrant(grant.deviceCode) == false)
        #expect(try await client.pollDeviceGrant(grant.deviceCode) == true)
        #expect(http.recorded[1].body.contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
        #expect(store.load().refreshToken == "r1")
        #expect(await client.signedIn)
    }

    @Test func aPairingOfferIsGivenAndAskedAboutAtOnce() async throws {
        let store = MemoryCredentialStore()
        let http = FakeHTTP { call in
            call.path == "/oauth/device_authorization"
                ? (200, #"{"device_code":"dc","user_code":"WDJB-MJHT","verification_uri":"https://h/?device","verification_uri_complete":"https://h/?device=WDJB-MJHT","expires_in":600,"interval":60}"#)
                : (200, self.tokens("a1", "r1"))
        }
        let client = ServerClient(server: server, store: store, transport: http, clientID: "test", clientName: "Test")
        let grant = try await client.startDeviceGrant(offer: "off-er_1")
        #expect(http.recorded[0].body == "client_id=test&client_name=Test&pairing_offer=off-er_1")
        // the interval is a minute, and the first ask does not wait for it
        try await client.waitForApproval(grant, askAtOnce: true)
        #expect(store.load().refreshToken == "r1")
    }

    @Test func tokensThatCouldNotBeKeptAreNoPairing() async throws {
        final class Refusing: CredentialStore, @unchecked Sendable {
            func load() -> Credentials { Credentials() }
            func save(_ credentials: Credentials) {}
            var saveFailure: String? { "the Keychain refused the credentials (status -34018)" }
        }
        let http = FakeHTTP { _ in (200, self.tokens("a1", "r1")) }
        let client = ServerClient(server: server, store: Refusing(), transport: http, clientID: "test", clientName: "Test")
        await #expect(throws: ServerError.self) { try await client.pollDeviceGrant("dc") }
    }

    @Test func aRefusedCodeThrows() async throws {
        let http = FakeHTTP { _ in (400, #"{"error":"access_denied","error_description":"The user said no"}"#) }
        let client = ServerClient(server: server, store: MemoryCredentialStore(), transport: http, clientID: "test", clientName: "Test")
        await #expect(throws: ServerError(status: 400, code: "access_denied", message: "The user said no")) { try await client.pollDeviceGrant("dc") }
    }

}

final class Counter: @unchecked Sendable {
    private let lock = NSLock()
    private var value = 0
    func next() -> Int { lock.withLock { defer { value += 1 }; return value } }
}
