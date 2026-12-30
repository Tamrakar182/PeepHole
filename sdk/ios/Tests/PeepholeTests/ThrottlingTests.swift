import Network
import PeepholeCore
import XCTest
@testable import Peephole

final class ThrottlingTests: XCTestCase {
    private var listener: NWListener!
    private var url: URL!
    private var hits = 0
    private let queue = DispatchQueue(label: "server")
    private let session: URLSession = {
        InspectedURLProtocol.install()
        return URLSession(configuration: .ephemeral)
    }()

    override func setUp() async throws {
        listener = try NWListener(using: .tcp, on: .any)
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else { return }
            connection.start(queue: self.queue)
            connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { _, _, _, _ in
                self.hits += 1
                let body = String(repeating: "x", count: 5000)
                let answer = "HTTP/1.1 200 OK\r\nContent-Length: 5000\r\nConnection: close\r\n\r\n\(body)"
                connection.send(content: Data(answer.utf8), completion: .contentProcessed { _ in })
            }
        }
        let ready = expectation(description: "server")
        listener.stateUpdateHandler = { if case .ready = $0 { ready.fulfill() } }
        listener.start(queue: queue)
        await fulfillment(of: [ready], timeout: 5)
        url = URL(string: "http://127.0.0.1:\(listener.port!.rawValue)/a")
    }

    override func tearDown() {
        throttle()
        listener.cancel()
    }

    private func throttle(latency: Int64 = 0, down: Int64 = 0, offline: Bool = false) {
        Throttling.shared.apply(throttle: ProtocolThrottle(latencyMs: latency, downloadKbps: down, uploadKbps: 0, offline: offline))
    }

    func testWaitsForTheAnswerAndItsBody() async throws {
        throttle(latency: 200, down: 160)
        let start = Date()
        let (data, response) = try await session.data(from: url)
        let took = Date().timeIntervalSince(start)
        XCTAssertEqual(data, Data(repeating: UInt8(ascii: "x"), count: 5000))
        XCTAssertEqual((response as? HTTPURLResponse)?.statusCode, 200)
        XCTAssertGreaterThan(took, 0.43)
        XCTAssertLessThan(took, 3)
    }

    func testFullSpeedStillWorks() async throws {
        let (data, _) = try await session.data(from: url)
        XCTAssertEqual(data.count, 5000)
    }

    func testOfflineCallsFail() async {
        throttle(offline: true)
        do {
            _ = try await session.data(from: url)
            XCTFail("reached the server")
        } catch {
            XCTAssertEqual((error as? URLError)?.code, .notConnectedToInternet)
        }
        XCTAssertEqual(queue.sync { hits }, 0)
    }

    func testCancellingEndsTheWait() async {
        throttle(latency: 10_000)
        let start = Date()
        let call = Task { try await session.data(from: url) }
        try? await Task.sleep(nanoseconds: 100_000_000)
        call.cancel()
        let result = await call.result
        XCTAssertThrowsError(try result.get())
        XCTAssertLessThan(Date().timeIntervalSince(start), 3)
    }
}
