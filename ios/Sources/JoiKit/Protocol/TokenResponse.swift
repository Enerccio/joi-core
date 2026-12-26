// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From TokenResponse.schema.json.

import Foundation

/// POST /oauth/token (RFC 6749, 5.1).
public struct TokenResponse: Codable, Hashable, Sendable {
    public var accessToken: String
    public var tokenType: String
    /// Seconds.
    public var expiresIn: Int
    public var refreshToken: String

    public init(accessToken: String, tokenType: String, expiresIn: Int, refreshToken: String) {
        self.accessToken = accessToken
        self.tokenType = tokenType
        self.expiresIn = expiresIn
        self.refreshToken = refreshToken
    }

    enum CodingKeys: String, CodingKey {
        case accessToken = "access_token"
        case tokenType = "token_type"
        case expiresIn = "expires_in"
        case refreshToken = "refresh_token"
    }
}
