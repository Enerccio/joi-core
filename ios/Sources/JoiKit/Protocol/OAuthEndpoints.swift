// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From OAuthEndpoints.schema.json.

import Foundation

/// Where the OAuth calls are (absolute URLs).
public struct OAuthEndpoints: Codable, Hashable, Sendable {
    /// Where a device asks for its codes (RFC 8628).
    public var deviceAuthorization: String
    /// Where it polls for its tokens and refreshes them.
    public var token: String
    /// The page the user approves the device on.
    public var verification: String

    public init(deviceAuthorization: String, token: String, verification: String) {
        self.deviceAuthorization = deviceAuthorization
        self.token = token
        self.verification = verification
    }
}
