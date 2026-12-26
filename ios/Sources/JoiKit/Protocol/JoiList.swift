// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From JoiList.schema.json.

import Foundation

/// GET /api/v1/jois: the assistants of the user, by name.
public struct JoiList: Codable, Hashable, Sendable {
    public var jois: [JoiSummary]

    public init(jois: [JoiSummary]) {
        self.jois = jois
    }
}
