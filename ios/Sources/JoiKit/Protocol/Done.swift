// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From Done.schema.json.

import Foundation

/// The done event: the last one of a stream that went well.
public struct Done: Codable, Hashable, Sendable {
    public var messageId: String
    /// Why some or all audio is missing.
    public var speechError: String?

    public init(messageId: String, speechError: String? = nil) {
        self.messageId = messageId
        self.speechError = speechError
    }
}
