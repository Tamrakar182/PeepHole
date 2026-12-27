import Foundation
#if DEBUG && !arch(x86_64)
import PeepholeCore
#endif

/// Shows this app's traffic in the Peephole tools. Call `start()` before creating a `URLSession`; it does nothing in
/// release builds.
public enum Peephole {
    public struct Options {
        /// Your computer's address. Real devices default to `PeepholeHost` in Info.plist.
        public var host: String?
        /// Bytes captured of each request and response body.
        public var maxBodyBytes = 256 * 1024
        /// Headers whose values are never sent to the tools.
        public var redactedHeaders: Set<String> = ["Authorization", "Proxy-Authorization", "Cookie", "Set-Cookie"]
        /// Hosts that are left alone, such as those with certificate pinning.
        public var ignoredHosts: Set<String> = []

        public init() {}
    }

    public static func start(_ options: Options = Options()) {
        #if DEBUG && !arch(x86_64)
        let defaults = PeepholeCore.Peephole.shared.config
        let config = defaults.doCopy(
            enabled: true,
            logToLogcat: false,
            logcatTag: defaults.logcatTag,
            maxBodyBytes: Int64(options.maxBodyBytes),
            maxFrameBytes: defaults.maxFrameBytes,
            redactHeaders: options.redactedHeaders,
            bufferSize: defaults.bufferSize,
            inspectDatabases: defaults.inspectDatabases
        )
        InspectedURLProtocol.ignoredHosts = options.ignoredHosts
        InspectedURLProtocol.install()
        InspectedWebSockets.install()
        PeepholeCore.Peephole.shared.start(config: config, host: options.host, port: PeepholeCore.Peephole.shared.DEFAULT_PORT)
        #endif
    }
}
