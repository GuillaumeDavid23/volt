import CarPlay
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneChargingTest.kt, PhoneRefuelTest.kt): here, the chargers the
/// app holds, the position iOS gives and the words of the screens.
final class VoltPlacesTests: XCTestCase {
  private let paris = CLLocationCoordinate2D(latitude: 48.8566, longitude: 2.3522)
  private var folder: URL!
  private var garage: VoltVehicles!

  override func setUp() {
    super.setUp()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    let defaults = UserDefaults(suiteName: folder.lastPathComponent)!
    defaults.set(false, forKey: "VoltWeatherOnline")
    garage = VoltVehicles(folder: folder, defaults: defaults)
  }

  override func tearDown() {
    try? FileManager.default.removeItem(at: folder)
    garage = nil
    super.tearDown()
  }

  private func location(age: TimeInterval = 0) -> CLLocation {
    CLLocation(coordinate: paris, altitude: 0, horizontalAccuracy: 5, verticalAccuracy: 5, course: -1, speed: 0,
               timestamp: Date(timeIntervalSinceNow: -age))
  }

  private func look(from location: CLLocation?) -> VoltNearest.Answer? {
    let answered = expectation(description: "The nearest chargers")
    var answer: VoltNearest.Answer?
    garage.nearest.look(.charger, from: location) {
      answer = $0
      answered.fulfill()
    }
    wait(for: [answered], timeout: 30)
    return answer
  }

  private func loadChargers() {
    garage.charging.load()
    let loaded = expectation(for: NSPredicate { [garage] _, _ in garage?.charging.sourceDate != nil }, evaluatedWith: nil)
    wait(for: [loaded], timeout: 60)
  }

  func testNearestChargersComeByDistanceWithTheirWords() throws {
    loadChargers()
    guard case .stops(let stops, let stale)? = look(from: location()) else { return XCTFail("Chargers are known in Paris") }
    XCTAssertNil(stale)
    XCTAssertGreaterThanOrEqual(stops.count, 3)
    XCTAssertEqual(stops.map(\.distanceKm), stops.map(\.distanceKm).sorted())
    XCTAssertLessThan(stops[0].distanceKm, 2)
    for stop in stops {
      XCTAssertFalse(VoltTexts.name(stop).isEmpty)
      XCTAssertFalse(VoltTexts.detail(stop).contains("volt_"), "Every text must exist: \(VoltTexts.detail(stop))")
      XCTAssertTrue(VoltTexts.detail(stop).contains(VoltString("volt_nearest_plug_unchecked")), "No car is known")
    }

    var chosen: PhoneNear?
    let template = CarPlayPlaces.nearestTemplate(stops, kind: .charger, staleMinutes: 1) { chosen = $0 }
    let items = try XCTUnwrap(template.sections.first?.items as? [CPListItem])
    XCTAssertEqual(items.count, 3)
    items[1].handler?(items[1]) {}
    XCTAssertEqual(chosen?.distanceKm, stops[1].distanceKm)
  }

  func testAnOldOrMissingPositionIsSaid() {
    guard case .noPosition? = look(from: nil) else { return XCTFail("No position") }
    guard case .oldPosition? = look(from: location(age: 600)) else { return XCTFail("Ten minutes are too old") }
  }

  func testHomeIsKeptAndOfferedInTheCar() throws {
    let places = garage.places
    XCTAssertNil(places[.home])
    XCTAssertTrue(places.set(.home, name: " 1 rue du Test ", at: paris))
    XCTAssertFalse(places.set(.work, name: "Nulle part", at: CLLocationCoordinate2D(latitude: 95, longitude: 0)))
    let again = VoltPlaces(core: PhonePlaces(folder: folder.path))
    XCTAssertEqual(again[.home]?.name, "1 rue du Test")
    XCTAssertNil(again[.work])

    var destination: PhonePlace?
    let section = CarPlayPlaces.shortcuts(garage: garage, here: location(), onPlace: { destination = $0 }, onNearest: { _ in })
    let items = try XCTUnwrap(section.items as? [CPListItem])
    XCTAssertEqual(items.map(\.text), [VoltString("volt_place_home"), VoltString("volt_nearest_charger_chip")],
                   "Work is not set: nothing in the car may ask to take the phone")
    items[0].handler?(items[0]) {}
    XCTAssertEqual(destination?.name, "1 rue du Test")

    places.setCharge(.home, kw: 7.4)
    XCTAssertEqual(places.chargeKw(.home), 7.4)
    places.clear(.home)
    XCTAssertEqual(places.chargeKw(.home), 0)
    XCTAssertNil(places[.home])
  }

  func testADestinationIsWhereItWasAsked() {
    let point = RoutingManager.voltDestination(at: paris, title: "Domicile")
    XCTAssertEqual(point.latitude, paris.latitude, accuracy: 1e-5)
    XCTAssertEqual(point.longitude, paris.longitude, accuracy: 1e-5)
    XCTAssertEqual(point.title, "Domicile")
    XCTAssertEqual(point.type, .finish)
  }
}
