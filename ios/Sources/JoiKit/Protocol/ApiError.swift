// Written by Joi's SwiftGenerator from the JSON Schemas of the protocol. Do not edit.
// From ApiError.schema.json.

import Foundation

/// The body of a failed call, the error event of a stream and the error frame of the node WebSocket.
public struct ApiError: Codable, Hashable, Sendable {
    /// A stable word: unauthorized, forbidden, not_found, bad_request, no_model, no_vision, bad_image, model_failed, busy, conflict, extension_rejected, unavailable, internal; on the node WebSocket also stopped, unsupported_version, bad_message.
    public var code: String
    /// For people.
    public var message: String

    public init(code: String, message: String) {
        self.code = code
        self.message = message
    }
}
