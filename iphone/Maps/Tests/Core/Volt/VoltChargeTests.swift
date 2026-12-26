import CarPlay
import VoltEvCore
@testable import VoltNav__Debug_
import XCTest

/// The rules are tested with the shared Kotlin code (PhoneChargingTest.kt): here, the car of the app and the words.
final class VoltChargeTests: XCTestCase {
  private var folder: URL!
  private var garage: VoltVehicles!
  private var charge: VoltCharge { garage.charge }
  private let fast = PhoneChargePower(isFast: true, kw: 100)

  override func setUpWithError() throws {
    try super.setUpWithError()
    folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    garage = VoltVehicles(folder: folder, defaults: UserDefaults(suiteName: folder.lastPathComponent)!)
    let figures = PhoneFigures()
    figures.set(field: .usableKwh, value: 46)
    garage.add(name: "Zoe", powertrain: .electric, fuel: .sp95, figures: figures)
  }

  override func tearDown() {
    garage.vehicles.forEach(garage.remove)
    UserDefaults.standard.removePersistentDomain(forName: folder.lastPathComponent)
    try? FileManager.default.removeItem(at: folder)
    super.tearDown()
  }

  func testChargeAsksForTheLevelThenSaysWhatItEstimates() {
    XCTAssertTrue(charge.canCharge)
    let unknown = charge.view(fast, target: 80)
    XCTAssertEqual(VoltTexts.warning(unknown), VoltString("volt_charge_level_needed"))
    XCTAssertNil(VoltTexts.basis(unknown))
    XCTAssertFalse(charge.start(fast, target: 80))

    garage.enterLevel(20)
    let before = charge.view(fast, target: 80)
    XCTAssertNil(VoltTexts.warning(before))
    XCTAssertEqual(VoltTexts.percent(before), VoltTexts.percent(20))
    XCTAssertEqual(VoltTexts.timeTitle(before), VoltString("volt_a451_charge_preview_label"))
    XCTAssertNotNil(before.minutesLeft)

    XCTAssertTrue(charge.start(fast, target: 80))
    XCTAssertTrue(charge.isRunning)
    let during = charge.view(fast, target: 80)
    XCTAssertEqual(during.basis, .estimated)
    XCTAssertEqual(VoltTexts.percent(during), VoltString("volt_charge_soc", 20))
    XCTAssertEqual(VoltTexts.timeTitle(during), VoltString("volt_prep_time_left_estimate"))
    XCTAssertTrue(VoltTexts.gauge(during).contains(VoltString("volt_a451_charge_gauge_estimated")))
    XCTAssertEqual(charge.leaveLevel.map(VoltTexts.source), VoltString("volt_charge_estimate_line", 20, 2))
  }

  func testLeavingKeepsTheLevelOfTheDriver() {
    garage.enterLevel(20)
    XCTAssertTrue(charge.start(fast, target: 80))
    let told = expectation(description: "told")
    XCTAssertTrue(charge.leave(78) { replan in
      XCTAssertNil(replan, "No guidance to say anything of")
      told.fulfill()
    })
    wait(for: [told], timeout: 5)
    XCTAssertFalse(charge.isRunning)
    XCTAssertEqual(garage.level.percent?.intValue, 78)
    XCTAssertNil(charge.leaveLevel)
  }

  func testTargetAlreadyReachedCanBeRaised() {
    garage.enterLevel(85)
    let view = charge.view(fast, target: 80)
    XCTAssertTrue(view.isReached)
    XCTAssertEqual(view.raiseTo?.intValue, 90)
    XCTAssertEqual(VoltTexts.reachedTitle(view), VoltString("volt_a451_charge_reached_title"))
    XCTAssertEqual(VoltTexts.reachedNote(view), VoltString("volt_a451_charge_reached_body"))
  }

  func testPowerOfTheChargerIsAmongTheUsualOnes() {
    let powers = charge.powers(stationKw: 120)
    XCTAssertEqual(powers.count, 9)
    XCTAssertEqual(powers[charge.powerIndex(in: powers, stationKw: 120)].kw, 120)
    XCTAssertEqual(VoltTexts.power(powers[0]), VoltString("volt_charge_power_ac", VoltTexts.number(3.7)))
    XCTAssertEqual(charge.target(planned: 63), 65)
    XCTAssertEqual(charge.target(planned: 0), 80)
  }

  func testTimesAreSaidWithTheirHours() {
    XCTAssertEqual(VoltTexts.about(minutes: 15), VoltString("volt_prep_time_min", 15))
    XCTAssertTrue(VoltTexts.about(minutes: 65).contains("05"))
  }

  func testCarSaysNothingWithoutAQuestionNorACharger() {
    XCTAssertNil(charge.question)
    XCTAssertNil(charge.offer)
    XCTAssertNil(garage.enRoute.proposal)
    var news = CarPlayNews()
    XCTAssertNil(news.next(garage))
  }
}
