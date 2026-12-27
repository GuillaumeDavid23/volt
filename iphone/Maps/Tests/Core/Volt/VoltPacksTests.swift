import CryptoKit
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhonePacksTest.kt): here, the network, the keys and the core.
final class VoltPacksTests: XCTestCase {
  private final class Server: URLProtocol {
    static var requests: [URLRequest] = []
    static var status = 200
    static var body = Data()
    static var isCut = false

    override static func canInit(with _: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
      Self.requests.append(request)
      let response = HTTPURLResponse(url: request.url!, statusCode: Self.status, httpVersion: nil,
                                     // Without a type, URLSession keeps the first bytes to guess it.
                                     headerFields: ["Content-Type": "application/octet-stream"])!
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocol(self, didLoad: Self.body)
      if Self.isCut {
        // A failure right after the bytes makes URLSession drop them.
        DispatchQueue.global().asyncAfter(deadline: .now() + 0.5) { [self] in
          client?.urlProtocol(self, didFailWithError: URLError(.networkConnectionLost))
        }
      } else {
        client?.urlProtocolDidFinishLoading(self)
      }
    }
  }

  private var folder: URL!
  private var defaults: UserDefaults!
  private var file: URL { folder.appendingPathComponent("pack.part") }

  override func setUpWithError() throws {
    try super.setUpWithError()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    defaults = UserDefaults(suiteName: folder.lastPathComponent)
    Server.requests = []
    Server.status = 200
    Server.body = Data("received".utf8)
    Server.isCut = false
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: folder)
    defaults.removePersistentDomain(forName: folder.lastPathComponent)
    super.tearDown()
  }

  private func host(access: String? = nil) -> VoltPackHost {
    let configuration = URLSessionConfiguration.ephemeral
    configuration.protocolClasses = [Server.self]
    let current = VoltPackAccess()
    current.current = { access }
    return VoltPackHost(defaults: defaults, access: current, configuration: configuration)
  }

  private func download(_ host: VoltPackHost, from: Int64 = 0, limit: Int64 = 100,
                        url: String = AppConstants.siteURL + "packs/a.gz") -> Int32 {
    host.download(url: url, path: file.path, from: from, limit: limit, wifiOnly: false) {}
  }

  private var written: String? { try? String(contentsOf: file, encoding: .utf8) }

  func testADownloadGoesOnWhereItStopped() throws {
    try Data("first ".utf8).write(to: file)
    Server.status = 206
    XCTAssertEqual(download(host(), from: 6), 206)
    XCTAssertEqual(written, "first received")
    XCTAssertEqual(Server.requests.last?.value(forHTTPHeaderField: "Range"), "bytes=6-")
    // A server that starts again from the beginning.
    Server.status = 200
    XCTAssertEqual(download(host(), from: 6), 200)
    XCTAssertEqual(written, "received")
  }

  func testFailuresAreTold() {
    Server.isCut = true
    XCTAssertEqual(download(host()), PhonePacks.companion.UNREACHABLE)
    XCTAssertEqual(written, "received")
    Server.isCut = false
    XCTAssertEqual(download(host(), limit: 3), 413)
    Server.status = 401
    XCTAssertEqual(download(host()), 401)
    XCTAssertEqual(written, "")
  }

  func testTheAccessOnlyGoesToTheServerOfVoltNav() {
    let host = host(access: "Basic abc")
    _ = download(host)
    XCTAssertEqual(Server.requests.last?.value(forHTTPHeaderField: "Authorization"), "Basic abc")
    _ = download(host, url: "https://example.org/a.gz")
    XCTAssertNil(Server.requests.last?.value(forHTTPHeaderField: "Authorization"))
  }

  func testTheAppHasTheKeyOfTheDataAndReadsIt() throws {
    let keys = try XCTUnwrap(Bundle.main.urls(forResourcesWithExtension: "pem", subdirectory: "data-keys"))
    XCTAssertFalse(keys.isEmpty)
    for key in keys { XCTAssertNotNil(try VoltPackHost.key(pem: String(contentsOf: key, encoding: .utf8))) }
    // A document signed by another key.
    let document = folder.appendingPathComponent("document"), signature = folder.appendingPathComponent("signature")
    try Data("{}".utf8).write(to: document)
    try Curve25519.Signing.PrivateKey().signature(for: Data("{}".utf8)).write(to: signature)
    XCTAssertFalse(host().isSigned(path: document.path, signaturePath: signature.path))
  }

  func testAKeyIsReadAsOpensslWritesIt() {
    let key = Curve25519.Signing.PrivateKey()
    let head = Data([0x30, 0x2A, 0x30, 0x05, 0x06, 0x03, 0x2B, 0x65, 0x70, 0x03, 0x21, 0x00])
    let body = (head + key.publicKey.rawRepresentation).base64EncodedString()
    let read = VoltPackHost.key(pem: "-----BEGIN PUBLIC KEY-----\n\(body)\n-----END PUBLIC KEY-----\n")
    XCTAssertEqual(read?.rawRepresentation, key.publicKey.rawRepresentation)
  }

  func testTheCoreReadsTheNationalIndexOfTheApp() throws {
    let bundled = try XCTUnwrap(Bundle.main.path(forResource: "places-index-FR", ofType: "sqlite.gz"))
    let host = host()
    let packs = PhonePacks(folder: folder.path, server: AppConstants.siteURL, versionCode: 1, host: host) { [] }
    packs.load(index: bundled, indexDate: "2026-12-20")
    let loaded = expectation(description: "loaded")
    host.background { loaded.fulfill() }
    wait(for: [loaded], timeout: 60)
    let index = folder.appendingPathComponent("places-index-FR.sqlite").path
    let fields = try XCTUnwrap(host.describe(path: index)).components(separatedBy: "\u{1F}")
    XCTAssertEqual(fields.count, 6)
    XCTAssertEqual(fields.first, "FR")
    XCTAssertEqual(fields.last, "places-index")
    XCTAssertEqual(host.meta(path: index, key: "nothing"), nil)
    XCTAssertNil(host.describe(path: bundled))
  }

  func testAFileThatIsNoPackIsRefusedWithWords() throws {
    let packs = PhonePacks(folder: folder.path, server: AppConstants.siteURL, versionCode: 1, host: host()) { [] }
    try Data("a photo".utf8).write(to: file)
    let done = expectation(description: "read")
    packs.add(path: file.path) { answer in
      XCTAssertEqual(answer.result, .notAPack)
      XCTAssertEqual(VoltPacks.text(of: answer), VoltString("volt_ios_import_not_a_pack"))
      XCTAssertFalse(VoltPacks.text(of: answer).hasPrefix("volt_"))
      done.fulfill()
    }
    wait(for: [done], timeout: 10)
  }
}
