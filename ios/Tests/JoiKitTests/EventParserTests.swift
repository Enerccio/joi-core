import Foundation
import Testing
@testable import JoiKit

@Suite struct EventParserTests {
    @Test func eventsAreReadHoweverTheyAreCut() {
        let text = ": keep-alive\n\nevent: text\ndata: {\"delta\": \"Žluť\"}\n\nevent: busy\r\ndata: {}\r\n\r\nevent: half"
        for size in [1, 2, 7, 1000] {
            var parser = EventParser()
            var events: [ServerEvent] = []
            var rest = Data(text.utf8)
            while !rest.isEmpty {
                events += parser.feed(Data(rest.prefix(size)))
                rest = Data(rest.dropFirst(size))
            }
            #expect(events == [ServerEvent(name: "text", data: Data("{\"delta\": \"Žluť\"}".utf8)), ServerEvent(name: "busy", data: Data("{}".utf8))])
        }
    }

    @Test func aStreamOfTheServerIsRead() async throws {
        let http = FakeHTTP { _ in (200, "event: a\ndata: 1\n\nevent: b\ndata: 2\n\n") }
        let client = ServerClient(server: URL(string: "https://joi.example.com")!, store: MemoryCredentialStore(Credentials(token: "t")), transport: http, clientID: "test", clientName: "Test")
        var names: [String] = []
        for try await event in try await client.events("/api/v1/events") { names.append(event.name) }
        #expect(names == ["a", "b"])
        #expect(http.recorded.first?.authorization == "Bearer t")
    }
}
