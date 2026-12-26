// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From ChatHistory.schema.json.

import Foundation

/// GET /api/v1/jois/{id}/chat (since 1.3): her latest exchanges, oldest first, and whether there are earlier ones (asked for with before, the id of the first one here).
public struct ChatHistory: Codable, Hashable, Sendable {
    public var messages: [ChatEntry]
    /// Whether there are earlier exchanges.
    public var more: Bool

    public init(messages: [ChatEntry], more: Bool) {
        self.messages = messages
        self.more = more
    }
}
