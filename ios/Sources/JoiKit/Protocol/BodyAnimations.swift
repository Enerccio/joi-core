// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From BodyAnimations.schema.json.

import Foundation

/// The animations a body plays.
public struct BodyAnimations: Codable, Hashable, Sendable {
    /// Whether it plays all of the user's animations (also those added later), else those chosen for it.
    public var all: Bool
    public var animations: [BodyAnimation]
    /// The .joia of them with their clips, null when none was written or it has none.
    public var joia: Download?

    public init(all: Bool, animations: [BodyAnimation], joia: Download? = nil) {
        self.all = all
        self.animations = animations
        self.joia = joia
    }
}
