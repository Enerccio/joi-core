import Foundation

/// An error in words for the user: the server's own, or what the system says of the connection.
public func describe(_ error: any Error) -> String {
    if let error = error as? ServerError { return error.message }
    if let error = error as? ContainerError { return error.description }
    return error.localizedDescription
}
