// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From ExtensionList.schema.json.

import Foundation

/// GET /api/v1/admin/extensions (since 1.13): the extensions of the server.
public struct ExtensionList: Codable, Hashable, Sendable {
    public var extensions: [ExtensionInfo]

    public init(extensions: [ExtensionInfo]) {
        self.extensions = extensions
    }
}
