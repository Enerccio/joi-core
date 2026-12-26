// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From BodyModel.schema.json.

import Foundation

/// A model of a body.
public struct BodyModel: Codable, Hashable, Sendable {
    public var id: String
    public var name: String?
    /// Its .joim, null when none was written yet.
    public var joim: Download?

    public init(id: String, name: String? = nil, joim: Download? = nil) {
        self.id = id
        self.name = name
        self.joim = joim
    }
}
