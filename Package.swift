// swift-tools-version:6.0
// NotchLink: macOS menu bar app that transfers files with a phone using the LocalSend protocol.
// LocalSendKit holds the protocol (networking, no UI) so it can be tested; NotchLink is the SwiftUI app.
import PackageDescription

let package = Package(
    name: "NotchLink",
    platforms: [.macOS(.v15)],
    targets: [
        .target(name: "LocalSendKit"),
        .executableTarget(name: "NotchLink", dependencies: ["LocalSendKit"]),
        .testTarget(name: "LocalSendKitTests", dependencies: ["LocalSendKit"]),
        .testTarget(name: "NotchLinkTests", dependencies: ["NotchLink"]),
    ],
    swiftLanguageModes: [.v5]
)
