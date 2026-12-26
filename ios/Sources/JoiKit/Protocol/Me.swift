// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From Me.schema.json.

import Foundation

/// GET /api/v1/me: whom the call acts for.
public struct Me: Codable, Hashable, Sendable {
    public var login: String
    /// The full name, else the login.
    public var name: String
    public var method: AuthMethod
    /// The scopes the call may use now (since 1.21 the names of the server's scopes: READ, WRITE, UPDATE, EXTENSIONS...): those of a token, the device scopes of an OAuth device, the local node and no auth; null from a server before 1.13.
    public var scopes: [String]?

    public init(login: String, name: String, method: AuthMethod, scopes: [String]? = nil) {
        self.login = login
        self.name = name
        self.method = method
        self.scopes = scopes
    }
}
