#if DEBUG && !arch(x86_64)
import Foundation
import ObjectiveC
import PeepholeCore

enum InspectedWebSockets {
    private final class State {
        let lock = NSLock()
        var id: String?
        var opened = false
        var ended = false
    }

    private static var stateKey: UInt8 = 0
    private static let creation = NSLock()

    static func install() { _ = installOnce }

    private static let installOnce: Void = {
        let session = URLSession(configuration: .ephemeral)
        let type: AnyClass = Swift.type(of: session.webSocketTask(with: URL(string: "ws://127.0.0.1")!))
        session.invalidateAndCancel()
        wrapSend(type)
        wrapReceive(type)
    }()

    private typealias SendCompletion = @convention(block) (NSError?) -> Void
    private typealias ReceiveCompletion = @convention(block) (AnyObject?, NSError?) -> Void

    private static func wrapSend(_ type: AnyClass) {
        let selector = NSSelectorFromString("sendMessage:completionHandler:")
        guard let method = class_getInstanceMethod(type, selector) else { return }
        typealias Function = @convention(c) (AnyObject, Selector, AnyObject, @escaping SendCompletion) -> Void
        let original = unsafeBitCast(method_getImplementation(method), to: Function.self)
        let replacement: @convention(block) (URLSessionWebSocketTask, AnyObject, @escaping SendCompletion) -> Void = { task, message, completion in
            guard let state = state(of: task) else { return original(task, selector, message, completion) }
            original(task, selector, message) { error in
                if let error { failed(task, state, error) } else { record(message, sent: true, task, state) }
                completion(error)
            }
        }
        method_setImplementation(method, imp_implementationWithBlock(replacement))
    }

    private static func wrapReceive(_ type: AnyClass) {
        let selector = NSSelectorFromString("receiveMessageWithCompletionHandler:")
        guard let method = class_getInstanceMethod(type, selector) else { return }
        typealias Function = @convention(c) (AnyObject, Selector, @escaping ReceiveCompletion) -> Void
        let original = unsafeBitCast(method_getImplementation(method), to: Function.self)
        let replacement: @convention(block) (URLSessionWebSocketTask, @escaping ReceiveCompletion) -> Void = { task, completion in
            guard let state = state(of: task) else { return original(task, selector, completion) }
            original(task, selector) { message, error in
                if let error { failed(task, state, error) } else if let message { record(message, sent: false, task, state) }
                completion(message, error)
            }
        }
        method_setImplementation(method, imp_implementationWithBlock(replacement))
    }

    private static func state(of task: URLSessionWebSocketTask) -> State? {
        if task.taskDescription == AppleCapture.shared.ownTaskName { return nil }
        creation.lock()
        defer { creation.unlock() }
        if let state = objc_getAssociatedObject(task, &stateKey) as? State { return state }
        let state = State()
        let request = task.originalRequest
        if InspectedURLProtocol.ignoredHosts.contains(request?.url?.host ?? "") { return nil }
        state.id = AppleCapture.shared.webSocketConnect(url: request?.url?.absoluteString ?? "", headers: request?.allHTTPHeaderFields ?? [:])
        objc_setAssociatedObject(task, &stateKey, state, .OBJC_ASSOCIATION_RETAIN)
        return state
    }

    private static func record(_ message: AnyObject, sent: Bool, _ task: URLSessionWebSocketTask, _ state: State) {
        guard let id = state.id else { return }
        opened(task, state)
        if let text = message.value(forKey: "string") as? String {
            AppleCapture.shared.webSocketText(id: id, sent: sent, text: text)
        } else if let data = message.value(forKey: "data") as? Data {
            AppleCapture.shared.webSocketData(id: id, sent: sent, data: data)
        }
    }

    private static func opened(_ task: URLSessionWebSocketTask, _ state: State) {
        state.lock.lock()
        let first = !state.opened
        state.opened = true
        state.lock.unlock()
        guard first, let id = state.id else { return }
        let response = task.response as? HTTPURLResponse
        AppleCapture.shared.webSocketOpen(
            id: id,
            code: Int32(response?.statusCode ?? 101),
            headers: response.map(InspectedURLProtocol.headers(of:)) ?? [:]
        )
    }

    private static func failed(_ task: URLSessionWebSocketTask, _ state: State, _ error: NSError) {
        state.lock.lock()
        let first = !state.ended
        state.ended = true
        state.lock.unlock()
        guard first, let id = state.id else { return }
        if task.closeCode != .invalid {
            opened(task, state)
            let reason = task.closeReason.flatMap { String(data: $0, encoding: .utf8) } ?? ""
            AppleCapture.shared.webSocketClosed(id: id, code: Int32(task.closeCode.rawValue), reason: reason)
        } else {
            AppleCapture.shared.webSocketFailure(id: id, error: error.localizedDescription)
        }
    }
}
#endif
