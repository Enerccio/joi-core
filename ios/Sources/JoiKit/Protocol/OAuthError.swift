// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From OAuthError.schema.json.

import Foundation

/// An error of an OAuth endpoint (RFC 6749, 5.2; RFC 8628, 3.5).
public struct OAuthError: Codable, Hashable, Sendable {
    public var error: String
    public var errorDescription: String?

    public init(error: String, errorDescription: String? = nil) {
        self.error = error
        self.errorDescription = errorDescription
    }

    enum CodingKeys: String, CodingKey {
        case error
        case errorDescription = "error_description"
    }
}
