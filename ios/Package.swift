// swift-tools-version: 6.0
import PackageDescription

// What every iOS app of an application on joi-core needs: the types of the core's protocol, the HTTP client with the pairing, her body
// (the files of the server and the renderer page of `renderer/` in a web view), her speech and the images of the user. `swift test` runs on the Mac.
let package = Package(
    name: "JoiKit",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "JoiKit", targets: ["JoiKit"]),
    ],
    targets: [
        .target(name: "JoiKit"),
        .testTarget(name: "JoiKitTests", dependencies: ["JoiKit"]),
    ]
)
