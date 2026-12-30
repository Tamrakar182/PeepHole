import Flutter
#if DEBUG && !arch(x86_64)
import PeepholeCore
#endif

public class PeepholeFlutterPlugin: NSObject, FlutterPlugin {
    private let control: FlutterMethodChannel

    private init(control: FlutterMethodChannel) {
        self.control = control
    }

    public static func register(with registrar: FlutterPluginRegistrar) {
        let control = FlutterMethodChannel(name: "peephole_flutter", binaryMessenger: registrar.messenger())
        registrar.addMethodCallDelegate(PeepholeFlutterPlugin(control: control), channel: control)
        #if DEBUG && !arch(x86_64)
        let messenger = registrar.messenger()
        let events = FlutterBasicMessageChannel(
            name: "peephole_flutter/events",
            binaryMessenger: messenger,
            codec: FlutterStringCodec.sharedInstance(),
            taskQueue: messenger.makeBackgroundTaskQueue?()
        )
        events.setMessageHandler { message, reply in
            if let line = message as? String { BridgeCapture.shared.emit(line: line) }
            reply(nil)
        }
        #endif
    }

    public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
        guard call.method == "start" else { return result(FlutterMethodNotImplemented) }
        #if DEBUG && !arch(x86_64)
        let arguments = call.arguments as? [String: Any]
        PeepholeCore.Peephole.shared.start(
            config: BridgeCapture.shared.config(options: arguments?["options"] as? String ?? "{}"),
            host: arguments?["host"] as? String,
            port: PeepholeCore.Peephole.shared.DEFAULT_PORT
        )
        Throttling.shared.observe { [control] line in
            DispatchQueue.main.async { control.invokeMethod("throttle", arguments: line) }
        }
        #endif
        result(nil)
    }
}
