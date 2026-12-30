#if DEBUG && !arch(x86_64)
import Foundation
import PeepholeCore

final class InspectedURLProtocol: URLProtocol {
    static var ignoredHosts: Set<String> = []

    private static let handledKey = "np.com.manjultamrakar.peephole.handled"
    private static let maxBufferedBody = 16 * 1024 * 1024
    private static let loader = Loader()

    private var id: String?
    private var started = Date()
    private var inner: URLSessionDataTask?
    private var stopped = false
    private var clientThread: Thread?
    private var clientModes: [String] = []
    private let lock = NSLock()
    private var response: HTTPURLResponse?
    private var body = Data()
    private var bodySize: Int64 = 0
    private var protocolName: String?
    private var throttled = false
    private lazy var delivery = DispatchQueue(label: "np.com.manjultamrakar.peephole.delivery")

    private static let installOnce: Void = {
        URLProtocol.registerClass(InspectedURLProtocol.self)
        for name in ["defaultSessionConfiguration", "ephemeralSessionConfiguration"] {
            guard let method = class_getClassMethod(URLSessionConfiguration.self, NSSelectorFromString(name)) else { continue }
            typealias Getter = @convention(c) (AnyObject, Selector) -> URLSessionConfiguration
            let original = unsafeBitCast(method_getImplementation(method), to: Getter.self)
            let replacement: @convention(block) (AnyObject) -> URLSessionConfiguration = { type in
                let configuration = original(type, NSSelectorFromString(name))
                let classes = configuration.protocolClasses ?? []
                if !classes.contains(where: { $0 == InspectedURLProtocol.self }) {
                    configuration.protocolClasses = [InspectedURLProtocol.self] + classes
                }
                return configuration
            }
            method_setImplementation(method, imp_implementationWithBlock(replacement))
        }
    }()

    static func install() { _ = installOnce }

    override class func canInit(with task: URLSessionTask) -> Bool {
        if task is URLSessionWebSocketTask { return false }
        return task.currentRequest.map(canInit(with:)) ?? false
    }

    override class func canInit(with request: URLRequest) -> Bool {
        guard let url = request.url, let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https" else { return false }
        return property(forKey: handledKey, in: request) == nil && !ignoredHosts.contains(url.host ?? "")
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        clientThread = Thread.current
        clientModes = [RunLoop.Mode.default.rawValue]
        if let mode = RunLoop.current.currentMode?.rawValue, !clientModes.contains(mode) { clientModes.append(mode) }
        started = Date()

        var copy = request
        let original = task?.originalRequest
        if copy.httpBody == nil, let data = original?.httpBody, original?.url == copy.url { copy.httpBody = data }
        if let data = copy.httpBody {
            begin(copy, body: data, size: Int64(data.count), omitted: nil)
        } else if let stream = copy.httpBodyStream {
            let length = copy.value(forHTTPHeaderField: "Content-Length").flatMap { Int($0) }
            guard let length, length <= Self.maxBufferedBody else {
                begin(copy, body: nil, size: Int64(length ?? -1), omitted: "Streaming body not captured")
                return
            }
            DispatchQueue.global(qos: .userInitiated).async {
                switch Self.read(stream) {
                case .success(let data):
                    copy.httpBody = data
                    self.begin(copy, body: data, size: Int64(data.count), omitted: nil)
                case .failure(let error):
                    self.onClient { $0.urlProtocol(self, didFailWithError: error) }
                }
            }
        } else {
            begin(copy, body: nil, size: 0, omitted: nil)
        }
    }

    private func begin(_ request: URLRequest, body: Data?, size: Int64, omitted: String?) {
        id = AppleCapture.shared.request(
            method: request.httpMethod ?? "GET",
            url: request.url?.absoluteString ?? "",
            headers: request.allHTTPHeaderFields ?? [:],
            body: body,
            bodySize: size,
            omittedReason: omitted
        )
        let marked = (request as NSURLRequest).mutableCopy() as! NSMutableURLRequest
        URLProtocol.setProperty(true, forKey: Self.handledKey, in: marked)
        throttled = Throttling.shared.isActive
        guard throttled else { return send(marked as URLRequest) }
        let wait = Throttling.shared.requestDelay(bodyBytes: size)
        delivery.async {
            self.pause(wait)
            if self.isStopped {
                self.finished(URLError(.cancelled), redirected: false)
            } else if Throttling.shared.isOffline {
                self.finished(URLError(.notConnectedToInternet), redirected: false)
            } else {
                self.send(marked as URLRequest)
            }
        }
    }

    private func send(_ request: URLRequest) {
        lock.lock()
        defer { lock.unlock() }
        if stopped { return }
        inner = Self.loader.start(request, for: self)
    }

    private var isStopped: Bool {
        lock.lock()
        defer { lock.unlock() }
        return stopped
    }

    private func pause(_ milliseconds: Int64) {
        let end = Date().addingTimeInterval(Double(milliseconds) / 1000)
        while !isStopped, case let left = end.timeIntervalSinceNow, left > 0 {
            Thread.sleep(forTimeInterval: min(left, 0.05))
        }
    }

    private func deliver(_ block: @escaping () -> Void) {
        if throttled { delivery.async(execute: block) } else { block() }
    }

    private func deliverSlowly(_ data: Data) {
        var rest = data[...]
        while !rest.isEmpty, !isStopped {
            let piece = Data(rest.prefix(Int(Throttling.shared.chunkBytes)))
            rest = rest.dropFirst(piece.count)
            pause(Throttling.shared.downloadDelay(bytes: Int64(piece.count)))
            onClient { $0.urlProtocol(self, didLoad: piece) }
        }
    }

    override func stopLoading() {
        lock.lock()
        stopped = true
        let inner = self.inner
        lock.unlock()
        inner?.cancel()
    }

    fileprivate func received(_ response: URLResponse) {
        lock.lock()
        self.response = response as? HTTPURLResponse
        lock.unlock()
        deliver { self.onClient { $0.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed) } }
    }

    fileprivate func received(_ data: Data) {
        lock.lock()
        let space = Int(AppleCapture.shared.maxBodyBytes) - body.count
        if space > 0 { body.append(data.prefix(space)) }
        bodySize += Int64(data.count)
        lock.unlock()
        if throttled {
            deliver { self.deliverSlowly(data) }
        } else {
            onClient { $0.urlProtocol(self, didLoad: data) }
        }
    }

    fileprivate func received(_ metrics: URLSessionTaskMetrics) {
        lock.lock()
        protocolName = metrics.transactionMetrics.last?.networkProtocolName
        lock.unlock()
    }

    fileprivate func redirected(to request: URLRequest, by response: HTTPURLResponse) {
        lock.lock()
        self.response = response
        lock.unlock()
        let next = (request as NSURLRequest).mutableCopy() as! NSMutableURLRequest
        URLProtocol.removeProperty(forKey: Self.handledKey, in: next)
        deliver { self.onClient { $0.urlProtocol(self, wasRedirectedTo: next as URLRequest, redirectResponse: response) } }
    }

    fileprivate func finished(_ error: Error?, redirected: Bool) {
        deliver { self.finish(error, redirected: redirected) }
    }

    private func finish(_ error: Error?, redirected: Bool) {
        lock.lock()
        let duration = Int64(Date().timeIntervalSince(started) * 1000)
        let (response, body, bodySize, protocolName, stopped) = (self.response, self.body, self.bodySize, self.protocolName, self.stopped)
        lock.unlock()
        if let id {
            if let response {
                AppleCapture.shared.response(
                    id: id,
                    code: Int32(response.statusCode),
                    message: HTTPURLResponse.localizedString(forStatusCode: response.statusCode),
                    protocolName: protocolName,
                    headers: Self.headers(of: response),
                    body: redirected ? nil : body,
                    bodySize: bodySize,
                    omittedReason: nil,
                    durationMs: duration
                )
            }
            if let error, !redirected, response == nil || !stopped {
                AppleCapture.shared.failure(id: id, error: stopped ? "Cancelled" : error.localizedDescription, durationMs: duration)
            }
        }
        if redirected {
            onClient { $0.urlProtocol(self, didFailWithError: NSError(domain: NSCocoaErrorDomain, code: NSUserCancelledError)) }
        } else if let error {
            onClient { $0.urlProtocol(self, didFailWithError: error) }
        } else {
            onClient { $0.urlProtocolDidFinishLoading(self) }
        }
    }

    static func headers(of response: HTTPURLResponse) -> [String: String] {
        var out: [String: String] = [:]
        for (name, value) in response.allHeaderFields { out["\(name)"] = "\(value)" }
        return out
    }

    private func onClient(_ block: @escaping (URLProtocolClient) -> Void) {
        guard let clientThread else { return }
        let call = ClientCall { [weak self] in
            guard let self, let client = self.client else { return }
            self.lock.lock()
            let stopped = self.stopped
            self.lock.unlock()
            if !stopped { block(client) }
        }
        call.perform(#selector(ClientCall.run), on: clientThread, with: nil, waitUntilDone: false, modes: clientModes)
    }

    private final class ClientCall: NSObject {
        private let block: () -> Void
        init(_ block: @escaping () -> Void) { self.block = block }
        @objc func run() { block() }
    }

    private static func read(_ stream: InputStream) -> Result<Data, Error> {
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 64 * 1024)
        while true {
            let count = stream.read(&buffer, maxLength: buffer.count)
            if count == 0 { return .success(data) }
            if count < 0 { return .failure(stream.streamError ?? URLError(.requestBodyStreamExhausted)) }
            data.append(contentsOf: buffer[0..<count])
        }
    }
}

private final class Loader: NSObject, URLSessionDataDelegate {
    private let lock = NSLock()
    private var calls: [Int: InspectedURLProtocol] = [:]
    private var redirected: Set<Int> = []
    private lazy var session: URLSession = {
        let configuration = URLSessionConfiguration.default
        configuration.protocolClasses = configuration.protocolClasses?.filter { $0 != InspectedURLProtocol.self }
        configuration.httpMaximumConnectionsPerHost = 64
        return URLSession(configuration: configuration, delegate: self, delegateQueue: nil)
    }()

    func start(_ request: URLRequest, for call: InspectedURLProtocol) -> URLSessionDataTask {
        lock.lock()
        defer { lock.unlock() }
        let task = session.dataTask(with: request)
        calls[task.taskIdentifier] = call
        task.resume()
        return task
    }

    private func call(_ task: URLSessionTask) -> InspectedURLProtocol? {
        lock.lock()
        defer { lock.unlock() }
        return calls[task.taskIdentifier]
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse, completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        call(dataTask)?.received(response)
        completionHandler(.allow)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        call(dataTask)?.received(data)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didFinishCollecting metrics: URLSessionTaskMetrics) {
        call(task)?.received(metrics)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        lock.lock()
        redirected.insert(task.taskIdentifier)
        lock.unlock()
        call(task)?.redirected(to: request, by: response)
        task.cancel()
        completionHandler(nil)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        lock.lock()
        let call = calls.removeValue(forKey: task.taskIdentifier)
        let wasRedirected = redirected.remove(task.taskIdentifier) != nil
        lock.unlock()
        call?.finished(error, redirected: wasRedirected)
    }
}
#endif
