// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From JoiSummary.schema.json.

import Foundation

/// An assistant in the list.
public struct JoiSummary: Codable, Hashable, Sendable {
    /// Her stable id (UUID).
    public var id: String
    public var name: String
    /// When she was last talked to (ISO 8601 date and time), null for never.
    public var lastChatted: Date?

    public init(id: String, name: String, lastChatted: Date? = nil) {
        self.id = id
        self.name = name
        self.lastChatted = lastChatted
    }
}
