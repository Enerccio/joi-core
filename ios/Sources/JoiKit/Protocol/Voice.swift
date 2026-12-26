// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From Voice.schema.json.

import Foundation

/// How an assistant speaks.
public struct Voice: Codable, Hashable, Sendable {
    /// The name of the speech model.
    public var model: String
    /// The name of the voice actor.
    public var actor: String
    /// How the voice sounds, in words, null when not described.
    public var description: String?

    public init(model: String, actor: String, description: String? = nil) {
        self.model = model
        self.actor = actor
        self.description = description
    }
}
