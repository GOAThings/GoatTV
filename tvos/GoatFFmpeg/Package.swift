// swift-tools-version:5.9
import PackageDescription

// O FFmpeg da GoatTV: o vídeo e o som que o aparelho não descodifica, e os contentores que o núcleo partilhado não lê.
// Num pacote à parte para se testar num Mac (`swift test`), com amostras de cada formato.
let package = Package(
    name: "GoatFFmpeg",
    platforms: [.tvOS(.v17), .iOS(.v17), .macOS(.v14)],
    products: [.library(name: "GoatFFmpeg", targets: ["GoatFFmpeg"])],
    dependencies: [
        .package(path: "../GoatCore"),
        .package(url: "https://github.com/superuser404notfound/FFmpegBuild", exact: "3.14.0"),
    ],
    targets: [
        .target(name: "GoatFFmpeg", dependencies: [
            "GoatCore",
            .product(name: "AetherFFmpegBuild", package: "FFmpegBuild"),
            .product(name: "AetherLibavcodec", package: "FFmpegBuild"),
            .product(name: "AetherLibavformat", package: "FFmpegBuild"),
            .product(name: "AetherLibavfilter", package: "FFmpegBuild"),
            .product(name: "AetherLibavutil", package: "FFmpegBuild"),
        ]),
        .testTarget(name: "GoatFFmpegTests", dependencies: ["GoatFFmpeg"], resources: [.copy("Fixtures")]),
    ]
)
