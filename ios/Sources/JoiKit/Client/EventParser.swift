import Foundation

/// One server-sent event.
public struct ServerEvent: Sendable, Equatable {
    public let name: String
    public let data: Data

    public init(name: String, data: Data) {
        self.name = name
        self.data = data
    }

    public func decode<T: Decodable>(_ type: T.Type = T.self) throws -> T {
        try JoiJSON.makeDecoder().decode(type, from: data)
    }
}

/// Puts events together from the pieces a connection delivers, however they are cut. Comments are skipped.
struct EventParser {
    private var line = Data()
    private var name = "message"
    private var data = Data()
    private var hasData = false

    mutating func feed(_ piece: Data) -> [ServerEvent] {
        var events: [ServerEvent] = []
        var rest = piece[...]
        while let end = rest.firstIndex(of: 0x0A) {
            line.append(rest[rest.startIndex..<end])
            rest = rest[rest.index(after: end)...]
            if line.last == 0x0D { line.removeLast() }
            if let event = take() { events.append(event) }
            line.removeAll(keepingCapacity: true)
        }
        line.append(rest)
        return events
    }

    private mutating func take() -> ServerEvent? {
        if line.isEmpty {
            defer {
                name = "message"
                data = Data()
                hasData = false
            }
            return hasData ? ServerEvent(name: name, data: data) : nil
        }
        guard let colon = line.firstIndex(of: 0x3A), colon != line.startIndex else { return nil }
        var value = line[line.index(after: colon)...]
        if value.first == 0x20 { value = value.dropFirst() }
        switch String(decoding: line[line.startIndex..<colon], as: UTF8.self) {
        case "event":
            name = String(decoding: value, as: UTF8.self)
        case "data":
            if hasData { data.append(0x0A) }
            data.append(contentsOf: value)
            hasData = true
        default:
            break
        }
        return nil
    }
}
