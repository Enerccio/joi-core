// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From JoiAnimations.schema.json.

import Foundation

/// The animations she plays in her states (since 1.2): ids of the user's animations, played from the .joia of her body; an id the body does not have is skipped.
public struct JoiAnimations: Codable, Hashable, Sendable {
    /// While she sleeps (loops).
    public var sleeping: String?
    /// As she goes to sleep.
    public var fallingAsleep: String?
    /// As she wakes up.
    public var wakingUp: String?
    /// While she waits; one at a time, chosen by the node.
    public var idle: [String]
    /// While she speaks; one at a time, chosen by the node.
    public var talking: [String]

    public init(sleeping: String? = nil, fallingAsleep: String? = nil, wakingUp: String? = nil, idle: [String], talking: [String]) {
        self.sleeping = sleeping
        self.fallingAsleep = fallingAsleep
        self.wakingUp = wakingUp
        self.idle = idle
        self.talking = talking
    }
}
