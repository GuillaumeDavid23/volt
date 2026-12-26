import CarPlay
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (VoltPhoneTest.kt): here, what iOS gives it and shows of it.
final class VoltVehiclesTests: XCTestCase {
  private var folder: URL!
  private var garage: VoltVehicles!

  override func setUp() {
    super.setUp()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    // Offline: no test asks MET Norway for a forecast.
    let defaults = UserDefaults(suiteName: folder.lastPathComponent)!
    defaults.set(false, forKey: "VoltWeatherOnline")
    garage = VoltVehicles(folder: folder, defaults: defaults)
  }

  override func tearDown() {
    for vehicle in garage.vehicles { garage.remove(vehicle) }
    try? FileManager.default.removeItem(at: folder)
    garage = nil
    super.tearDown()
  }

  private func addE208() async throws {
    let loaded = await garage.catalog.value
    let catalog = try XCTUnwrap(loaded, "The app must hold the catalogue of Android")
    try garage.add(XCTUnwrap(catalog.search(query: "e-208").first))
  }

  private func addDiesel() {
    let figures = PhoneFigures()
    figures.set(field: .litersPer100km, value: 5)
    figures.set(field: .tankLiters, value: 50)
    garage.add(name: "308", powertrain: .diesel, fuel: .diesel, figures: figures)
  }

  /// Due north and flat at 90 km/h, one point per kilometre: the layout of voltEnergyProfile.
  private func route(km: Int) -> Data {
    let points: [Double] = (0 ... km).flatMap { step -> [Double] in
      let at = Double(step)
      return [45 + at / 111.2, 2, at * 1000, at * 40, 50]
    }
    return points.withUnsafeBytes { Data($0) }
  }

  @MainActor
  func testRouteGivesTheBatteryLeftOnArrival() async throws {
    try await addE208()
    garage.routeChanged(route(km: 100))
    XCTAssertTrue(garage.hasRoute)
    let unknown = try XCTUnwrap(garage.trip)
    XCTAssertNil(unknown.arrival, "Without a level, no arrival may be shown")
    XCTAssertNotNil(unknown.kwh)

    garage.enterLevel(80)
    let arrival = try XCTUnwrap(garage.trip?.arrival)
    XCTAssertEqual(arrival.kind, .ok)
    XCTAssertTrue((20 ..< 70).contains(arrival.percent), "\(arrival.percent) %")

    garage.enterLevel(10)
    XCTAssertEqual(garage.trip?.arrival?.kind, .insufficient)

    garage.routeRequested()
    XCTAssertNil(garage.trip)
    garage.routeChanged(nil)
    XCTAssertFalse(garage.hasRoute)
  }

  @MainActor
  func testGarageIsKeptAndWorded() async throws {
    try await addE208()
    garage.enterLevel(63)
    let again = VoltVehicles(folder: folder, defaults: .standard)
    let vehicle = try XCTUnwrap(again.activeVehicle)
    XCTAssertEqual(vehicle.powertrain, .electric)
    XCTAssertEqual(again.level.percent?.intValue, 63)
    XCTAssertTrue(VoltTexts.left(again.level, in: vehicle).contains("63"))
    XCTAssertFalse(VoltTexts.describe(vehicle).contains("volt_"), "Every text must exist")
    XCTAssertFalse(VoltTexts.detail(again.level, in: vehicle).contains("volt_"))
  }

  func testTypedNumbers() {
    XCTAssertEqual(VoltTexts.typedNumber(" 6,4 "), 6.4)
    XCTAssertEqual(VoltTexts.typedNumber("6.4"), 6.4)
    XCTAssertNil(VoltTexts.typedNumber("abc"))
  }

  @MainActor
  func testCarOffersTheLevelsAndTakesTheOneChosen() async throws {
    try await addE208()
    garage.routeChanged(route(km: 100))
    var isClosed = false
    let vehicle = try XCTUnwrap(garage.activeVehicle)
    let template = CarPlayEnergy.levelTemplate(garage: garage, vehicle: vehicle) { isClosed = true }
    let items = try XCTUnwrap(template.sections.first?.items as? [CPListItem])
    XCTAssertEqual(items.count, 10)
    XCTAssertEqual(try CarPlayEnergy.title(XCTUnwrap(garage.trip), of: vehicle), VoltString("volt_vehicle_battery"))

    items[1].handler?(items[1]) {}
    XCTAssertTrue(isClosed)
    XCTAssertEqual(garage.level.percent?.intValue, 90)
    let trip = try XCTUnwrap(garage.trip)
    let arrival = try Int(XCTUnwrap(trip.arrival).percent)
    XCTAssertEqual(CarPlayEnergy.title(trip, of: vehicle), VoltString("volt_car_prep_arrival", arrival))
  }

  func testCarFillsATankByTenths() throws {
    addDiesel()
    garage.routeChanged(route(km: 100))
    let vehicle = try XCTUnwrap(garage.activeVehicle)
    let template = CarPlayEnergy.levelTemplate(garage: garage, vehicle: vehicle) {}
    let half = try XCTUnwrap(template.sections.first?.items[5] as? CPListItem)
    half.handler?(half) {}
    XCTAssertEqual(try XCTUnwrap(garage.level.fuelLiters?.value), 25, accuracy: 0.01)
    XCTAssertNil(garage.level.percent, "A diesel has no battery to show")
  }

  func testInterruptedTripIsOfferedAtTheNextStartUntilItIsGivenUp() throws {
    let file = folder.appendingPathComponent("volt_trip_snapshot.json")
    let anHourAgo = Int64(Date().timeIntervalSince1970 * 1000) - 3_600_000
    let trip = """
    {"version":4,"status":"DRIVING","destination":{"lat":46,"lon":2,"title":"Arrivée","passed":false},
    "stops":[{"lat":45.5,"lon":2,"title":"⚡ Borne","chargeId":"A","passed":false}],"routing":"car",
    "remainingKm":142.4,"remainingS":7800,"lastActivity":\(anHourAgo),"charging":false,"tripId":"trip-1"}
    """
    try trip.write(to: file, atomically: true, encoding: .utf8)
    garage.resume.startup()
    let card = try XCTUnwrap(garage.resume.card)
    XCTAssertEqual(VoltTexts.destination(card), "Arrivée")
    XCTAssertNil(card.batteryPercent, "Without a level, the preparation asks for it")
    let left = VoltTexts.join([VoltString("volt_trip_km", "142"), VoltTexts.duration(7800),
                               VoltPlural("volt_trip_stops", 1)])
    XCTAssertEqual(VoltTexts.left(card), VoltString("volt_resume_left", left))

    garage.resume.abandon()
    XCTAssertNil(garage.resume.card)
    XCTAssertFalse(FileManager.default.fileExists(atPath: file.path))
  }

  func testNoButtonInTheCarWithoutAVehicle() {
    XCTAssertNil(CarPlayEnergy.button(trip: nil, plan: garage.charging.plan, vehicle: nil) {})
  }
}
