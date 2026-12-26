// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From AudioChunk.schema.json.

import Foundation

/// The audio event: one piece of the reply spoken, a whole file of its type; play them in order.
public struct AudioChunk: Codable, Hashable, Sendable {
    /// 0, 1, 2... in the order to play them.
    public var index: Int
    /// The words of the piece.
    public var text: String
    public var mimeType: String
    /// Base64.
    public var data: Data

    public init(index: Int, text: String, mimeType: String, data: Data) {
        self.index = index
        self.text = text
        self.mimeType = mimeType
        self.data = data
    }
}
