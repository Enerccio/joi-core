// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From BodyPartState.schema.json.

import Foundation

/// A state of a part (since 1.5): what a node sets on the model to put the part in it.
public struct BodyPartState: Codable, Hashable, Sendable {
    /// The state's id (shown or hidden for a single toggle).
    public var id: String
    /// What she calls the state: a group's name of it, for a single toggle the words the user gave the state (worn, taken off), else shown or hidden. Show it; match on the id.
    public var name: String
    /// Whether it is the part's default state.
    public var `default`: Bool
    /// The part's toggles as this state sets them.
    public var toggles: [BodyToggle]

    public init(id: String, name: String, `default`: Bool, toggles: [BodyToggle]) {
        self.id = id
        self.name = name
        self.`default` = `default`
        self.toggles = toggles
    }
}
