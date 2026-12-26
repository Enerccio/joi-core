// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From Audio.schema.json.

import Foundation

/// Spoken audio.
public struct Audio: Codable, Hashable, Sendable {
    /// audio/mpeg, audio/wav...
    public var mimeType: String
    /// The bytes, Base64.
    public var data: Data

    public init(mimeType: String, data: Data) {
        self.mimeType = mimeType
        self.data = data
    }
}
