// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From AuthInfo.schema.json.

import Foundation

/// How the server takes calls now.
public struct AuthInfo: Codable, Hashable, Sendable {
    /// What is offered, in the order a client should prefer them.
    public var methods: [AuthMethod]
    public var oauth: OAuthEndpoints?

    public init(methods: [AuthMethod], oauth: OAuthEndpoints? = nil) {
        self.methods = methods
        self.oauth = oauth
    }
}
