import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneTestersTest.kt): here, what the iPhone keeps and sends, the
/// first run and the words of the screens.
final class VoltTestersTests: XCTestCase {
  private final class Store: NSObject, PhoneTesterStore {
    var values: [String: String] = [:]
    var secret: String?

    func read(name: String) -> String? { values[name] }
    func write(name: String, value: String?) { values[name] = value }
    func randomId() -> String { "install" }
  }

  private final class Net: NSObject, PhoneTesterNet {
    var answers: [String: (Int32, String)] = [:]
    private(set) var paths: [String] = []

    func send(request: PhoneTesterRequest, done: @escaping (KotlinInt, String) -> Void) {
      paths.append(request.path)
      let (status, text) = answers[request.path] ?? (0, "")
      done(KotlinInt(value: status), text)
    }
  }

  /// The server of the requests made by iOS.
  private final class Server: URLProtocol {
    static var requests: [URLRequest] = []

    override static func canInit(with _: URLRequest) -> Bool { true }
    override static func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
      Self.requests.append(request)
      let response = HTTPURLResponse(url: request.url!, statusCode: 403, httpVersion: nil, headerFields: nil)!
      client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
      client?.urlProtocol(self, didLoad: Data("{\"error\":\"no_access\"}".utf8))
      client?.urlProtocolDidFinishLoading(self)
    }
  }

  private let tester = """
  {"device":"d1","key":"k1","name":"Camille","channel":"alpha","held":[],"missions":[],"user_id":"u1",\
  "username":"Camille","email":null,"tester":true,"recovery_code":"ABCDEFGHJKMN"}
  """

  private var folder: URL!
  private var defaults: UserDefaults!
  private let store = Store()
  private let net = Net()

  override func setUp() {
    super.setUp()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    defaults = UserDefaults(suiteName: folder.lastPathComponent)
    defaults.set(false, forKey: "VoltWeatherOnline")
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: folder)
    defaults.removePersistentDomain(forName: folder.lastPathComponent)
    super.tearDown()
  }

  private func garage() -> VoltVehicles {
    VoltVehicles(folder: folder, defaults: defaults, testerStore: store, testerNet: net)
  }

  private func join(_ testers: VoltTesters) {
    net.answers["enroll"] = (200, tester)
    testers.core.enroll(code: "0123456789AB", username: "Camille", email: "", age15: true, done: testers.keepCode)
  }

  func testAFreshPhoneAsksTheServerNothing() {
    let testers = garage().testers
    testers.start()
    XCTAssertNil(testers.authorization)
    XCTAssertTrue(net.paths.isEmpty)
  }

  func testTheInvitationOpensThePrivateFilesOfTheServer() {
    let testers = garage().testers
    testers.start()
    var changes = 0
    testers.onAccessChange = { changes += 1 }
    join(testers)
    XCTAssertEqual(testers.authorization, "Basic " + Data("d1:k1".utf8).base64EncodedString())
    XCTAssertEqual(changes, 1)
    XCTAssertEqual(testers.recoveryCode, "ABCDEFGHJKMN")
    XCTAssertEqual(store.secret, "k1")
    XCTAssertFalse(store.values.values.contains { $0.contains("k1") || $0.contains("ABCDEFGHJKMN") })
    // Found again at the next start, except the recovery code.
    let next = garage().testers
    XCTAssertEqual(next.authorization, testers.authorization)
    XCTAssertNil(next.recoveryCode)
  }

  func testARequestSaysNothingOfThePhoneAndRefusalsAreRead() {
    let configuration = URLSessionConfiguration.ephemeral
    configuration.protocolClasses = [Server.self]
    Server.requests = []
    let testers = PhoneTesters(folder: folder.path, store: store, net: VoltTesterNet(configuration: configuration),
                               versionCode: 7)
    let answered = expectation(description: "answer")
    testers.recover(code: "ABCDEFGHJKMN") { answer in
      XCTAssertTrue(Thread.isMainThread)
      XCTAssertEqual(answer.error, "no_access")
      answered.fulfill()
    }
    wait(for: [answered], timeout: 10)
    XCTAssertEqual(Server.requests.first?.url?.host, URL(string: AppConstants.siteURL)?.host)
    XCTAssertEqual(Server.requests.first?.value(forHTTPHeaderField: "User-Agent"), "VoltNav-testers/1")
    XCTAssertNil(Server.requests.first?.value(forHTTPHeaderField: "Authorization"))
  }

  func testTheFirstRunGoesOnWhereItWasLeftAndEndsForGood() {
    let garage = garage()
    garage.firstRun.refresh()
    XCTAssertEqual(garage.firstRun.step, .welcome)
    garage.firstRun.next()
    XCTAssertEqual(garage.firstRun.step, .vehicle)
    let next = self.garage().firstRun
    next.refresh()
    XCTAssertEqual(next.step, .vehicle)
    next.back()
    XCTAssertEqual(next.step, .welcome)
    next.finish()
    XCTAssertNil(next.step)
    let last = self.garage().firstRun
    last.refresh()
    XCTAssertNil(last.step)
  }

  func testAReportShowsWhatLeavesAndThePlaceOnlyWhenAsked() {
    let garage = garage()
    join(garage.testers)
    let context = PhoneReportContext(app: "1 (7)", system: "18.0", model: "iPhone", remainingKm: nil, isCarPlay: true,
                                     here: PhoneSpot(latitude: 45, longitude: 2))
    let moment = garage.reports.now(context: context)
    let shown = VoltTexts.preview(moment, withContext: true, withPlace: false)
    XCTAssertTrue(shown.contains("CarPlay : \(VoltString("volt_testers_yes"))"), shown)
    XCTAssertFalse(shown.contains(VoltString("volt_testers_ctx_lat")), shown)
    XCTAssertFalse(shown.contains("volt_"), shown)
    XCTAssertTrue(VoltTexts.preview(moment, withContext: false, withPlace: true)
      .contains(VoltString("volt_testers_ctx_lat")))
  }

  func testThePictureOfAReportIsMadeSmaller() {
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    let large = UIGraphicsImageRenderer(size: CGSize(width: 3200, height: 1000), format: format).image { _ in }
    XCTAssertEqual(PicturePicker.redrawn(large).size, CGSize(width: 1600, height: 500))
    XCTAssertNotNil(PicturePicker.jpeg(large))
  }

  func testEveryRefusalHasItsWords() {
    for error in ["taken", "reserved", "bad_username", "username_required", "expired", "used_up", "too_many_devices",
                  "too_many", "age_required", "suspended", "bad_email", "unknown_code", "no_access", nil] {
      for text in [VoltTexts.joining(error), VoltTexts.profile(error), VoltTexts.username(error, isInvited: true)] {
        XCTAssertFalse(text?.hasPrefix("volt_") ?? false, error ?? "nil")
      }
    }
    XCTAssertTrue(VoltPlural("volt_nearby_download", 2, "10 MB").contains("10 MB"))
  }

  func testTheTripNoteHasItsWords() {
    let words = EvTripRating.entries.map { VoltTexts.title($0) } + EvTripTopic.entries.map { VoltTexts.title($0) }
    XCTAssertEqual(Set(words).count, words.count)
    XCTAssertFalse(words.contains { $0.hasPrefix("volt_") })
    XCTAssertTrue(VoltTexts.guided(minutes: 42, km: 37.6).contains("38"))
    XCTAssertFalse(VoltTexts.guided(minutes: 42, km: nil).contains("38"))
  }
}
