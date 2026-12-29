// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Peephole",
    platforms: [.iOS(.v15)],
    products: [.library(name: "Peephole", targets: ["Peephole"])],
    targets: [
        .binaryTarget(
            name: "PeepholeCore",
            url: "https://github.com/Tamrakar182/PeepHole/releases/download/v0.3.1/PeepholeCore.xcframework.zip",
            checksum: "6e83b246ef4c3fa2aa44438f5c8e1a3a046fb1543ede54c01e893b3864e71ced"
        ),
        .target(name: "Peephole", dependencies: ["PeepholeCore"], path: "sdk/ios/Sources/Peephole"),
    ]
)
