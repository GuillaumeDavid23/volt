import CarPlay
import CryptoKit
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneRoadsTest.kt): here, the file iOS gives it, the settings and
/// the words of the phone and the car. The road goes due north from 45° N on the meridian of 2° E: no real place.
final class VoltRoadsTests: XCTestCase {
  private final class Roads: NSObject, PhoneTrafficMap {
    var marks: [PhoneRoadMark] = []

    func carRoads(from _: PhoneTripPlace, to _: PhoneTripPlace, marginM _: Double) -> [String] { [] }
    func show(marks: [PhoneRoadMark]) { self.marks = marks }
    func avoidedClosures() -> [String] { [] }
    func closuresFolder() -> String { NSTemporaryDirectory() }
  }

  private var folder: URL!
  private var defaults: UserDefaults!

  override func setUp() {
    super.setUp()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    defaults = UserDefaults(suiteName: folder.lastPathComponent)
    defaults.set(false, forKey: "VoltWeatherOnline")
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: folder)
    super.tearDown()
  }

  /// The gzip around the deflate of iOS: header, CRC-32 and size.
  private func gzip(_ text: String) throws -> Data {
    let plain = Data(text.utf8)
    var crc: UInt32 = 0xFFFF_FFFF
    for byte in plain {
      crc ^= UInt32(byte)
      for _ in 0 ..< 8 { crc = (crc >> 1) ^ (crc & 1 == 1 ? 0xEDB8_8320 : 0) }
    }
    var data = Data([0x1F, 0x8B, 8, 0, 0, 0, 0, 0, 0, 3])
    try data.append((plain as NSData).compressed(using: .zlib) as Data)
    for value in [~crc, UInt32(plain.count)] {
      withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) }
    }
    return data
  }

  private func trafficFile() throws -> (path: String, sha256: String, validUntil: Int64) {
    let now = Int64(Date().timeIntervalSince1970)
    let columns = "id version source producer category kind closed certainty status start_s end_s severity road direction "
      + "lanes_restricted points observed_s location"
    let accident = ["one", "1", "bf", "DIR Test", "accident", "", "0", "certain", "active", "", "", "high", "A0013", "",
                    "", "45.053957,2.0", "\(now - 120)", ""]
    let text = ["#volt-traffic-1\tproduced_s=\(now)", columns.replacingOccurrences(of: " ", with: "\t"),
                accident.joined(separator: "\t")].joined(separator: "\n")
    let data = try gzip(text)
    let file = folder.appendingPathComponent("download")
    try data.write(to: file)
    return (file.path, SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined(), now + 1200)
  }

  func testAnEventAheadIsToldWithItsSource() throws {
    let core = VoltPhone(folder: folder.path), roads = Roads()
    let traffic = core.trafficOn(map: VoltRouteMap(avoids: VoltAvoids()), roads: roads)
    let file = try trafficFile()
    XCTAssertThrowsError(try traffic.install(path: file.path, sha256: "00", validUntilS: file.validUntil))
    XCTAssertFalse(traffic.hasFile)
    try traffic.install(path: file.path, sha256: file.sha256, validUntilS: file.validUntil)
    traffic.isOn = true

    let route: [Double] = (0 ... 20).flatMap { step -> [Double] in
      let km = Double(step)
      return [45 + km / 111.2, 2, km * 1000, km * 40, 50]
    }
    core.routeBuilt(flat: KotlinDoubleArray.of(route.withUnsafeBytes { Data($0) }))
    core.setNavigating(active: true)
    defer { core.setNavigating(active: false) }
    let told = expectation(for: NSPredicate { _, _ in
      traffic.follow(passedM: 0, remainingS: 800)
      return !traffic.ahead.isEmpty
    }, evaluatedWith: nil)
    wait(for: [told], timeout: 30)

    let event = try XCTUnwrap(traffic.near.first)
    XCTAssertEqual(event.kind, .accident)
    XCTAssertTrue(VoltTexts.title(event).hasSuffix("A13"))
    let banner = try XCTUnwrap(VoltTexts.banner(traffic.near))
    XCTAssertTrue(banner.contains("DIR Test"), "The licence of the data asks for its source: \(banner)")
    XCTAssertFalse(banner.contains("volt_"), "Every text must exist: \(banner)")
    XCTAssertEqual(roads.marks.count, 1)

    let alert = try CarPlayNews.alert(XCTUnwrap(traffic.nextAlert()))
    XCTAssertEqual(alert.titleVariants, [VoltTexts.title(event)])
    XCTAssertTrue(alert.subtitleVariants.first?.contains("DIR Test") == true)
    XCTAssertNil(traffic.nextAlert(), "An event covers the map of the car once")

    let list = CarPlayNews.eventsTemplate(traffic.ahead)
    XCTAssertEqual(list.sections.first?.items.count, 1)
    XCTAssertTrue(CarPlayNews.eventsTemplate([]).sections.isEmpty)
    XCTAssertEqual(CarPlayNews.eventsTemplate([]).emptyViewTitleVariants, [VoltString("volt_car_events_none")])
  }

  func testTheSettingsStartAsOnAndroidAndAreFollowed() {
    let garage = VoltVehicles(folder: folder, defaults: defaults)
    XCTAssertTrue(garage.traffic.isOn)
    XCTAssertFalse(defaults.bool(forKey: VoltDriving.Setting.alerts.rawValue), "No alert before it is asked for")
    let assist = garage.driving.assist
    XCTAssertTrue(assist.showsZones && assist.saysZones)
    XCTAssertFalse(assist.saysOverspeed)
    XCTAssertEqual(assist.toleranceKmh, 3)

    defaults.set(false, forKey: VoltDriving.Setting.zones.rawValue)
    defaults.set(10, forKey: VoltDriving.Setting.tolerance.rawValue)
    garage.driving.settingsChanged()
    XCTAssertFalse(assist.showsZones)
    XCTAssertEqual(assist.toleranceKmh, 10)
  }

  func testDangerZonesAreWordedWithoutAnyPlace() {
    XCTAssertNil(VoltTexts.zone(nil))
    XCTAssertEqual(VoltTexts.zone(1240), VoltString("volt_assist_banner", VoltString("volt_assist_km", VoltTexts.number(1.2))))
    XCTAssertEqual(VoltTexts.zone(20), VoltString("volt_assist_banner", VoltString("volt_assist_m", 50)))
    XCTAssertEqual(VoltString("volt_assist_spoken_overspeed", language: "fr", 80), "Vitesse limitée à 80")
    XCTAssertEqual(VoltString("volt_assist_spoken_overspeed", language: "en", 80), "Speed limit 80")
  }
}
