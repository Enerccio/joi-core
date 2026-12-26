// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From ServerInfo.schema.json.

import Foundation

/// GET /api/v1: what the server is and how to call it. Needs no auth.
public struct ServerInfo: Codable, Hashable, Sendable {
    /// The version of the API, major.minor.
    public var `protocol`: String
    /// The name of the server software.
    public var server: String
    /// Its version.
    public var version: String
    public var auth: AuthInfo

    public init(`protocol`: String, server: String, version: String, auth: AuthInfo) {
        self.`protocol` = `protocol`
        self.server = server
        self.version = version
        self.auth = auth
    }
}
