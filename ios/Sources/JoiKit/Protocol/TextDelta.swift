// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From TextDelta.schema.json.

import Foundation

/// The text and reasoning events: the next piece as the model writes it.
public struct TextDelta: Codable, Hashable, Sendable {
    public var delta: String

    public init(delta: String) {
        self.delta = delta
    }
}
