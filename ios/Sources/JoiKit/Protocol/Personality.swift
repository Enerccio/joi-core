// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From Personality.schema.json.

import Foundation

/// A personality.
public struct Personality: Codable, Hashable, Sendable {
    /// Its stable key.
    public var key: String
    /// Its name in the user's language.
    public var name: String

    public init(key: String, name: String) {
        self.key = key
        self.name = name
    }
}
