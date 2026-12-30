// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "Peephole",
    platforms: [.iOS(.v15)],
    products: [.library(name: "Peephole", targets: ["Peephole"])],
    targets: [
        .binaryTarget(
            name: "PeepholeCore",
            url: "https://github.com/Tamrakar182/PeepHole/releases/download/v0.6.0/PeepholeCore.xcframework.zip",
            checksum: "8f3f2509a016e792b233a12a87a54017817ed214109a516e14157185982e80c8"
        ),
        .target(name: "Peephole", dependencies: ["PeepholeCore"], path: "sdk/ios/Sources/Peephole"),
    ]
)
