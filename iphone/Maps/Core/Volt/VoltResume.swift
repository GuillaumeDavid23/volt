import Combine
import VoltEvCore

/// The trip interrupted when the app was closed, offered at the next start. The rules are in the Kotlin code shared with
/// Android (PhoneResume.kt). Main thread only, as that code.
final class VoltResume: ObservableObject {
  /// The trip waiting for « Reprendre » or « Abandonner ce trajet ».
  @Published private(set) var card: PhoneResumeCard?

  private let core: PhoneResume

  init(core: PhoneResume) {
    self.core = core
  }

  /// Once the map is there: a kept route comes back by itself, an interrupted trip is offered.
  func startup() {
    core.startup()
    refresh()
  }

  /// A level may arrive while the driver looks at the card, and a route elsewhere ends the trip.
  func refresh() {
    guard let now = core.card else {
      if card != nil { card = nil }
      return
    }
    card = now
  }

  func resume() {
    guard card != nil else { return }
    MWMRouter.setType(.vehicle)
    let isCharging = (card?.chargeStartedAtMs ?? 0) > 0
    let hasItsCar = core.resume()
    refresh()
    if isCharging { VoltScreens.openCharge() }
    if !hasItsCar { Toast.show(withText: VoltString("volt_resume_vehicle_gone")) }
  }

  func abandon() {
    core.abandon()
    refresh()
  }

  // MARK: - What the map and the router tell

  func moved() { core.moved() }

  func routeBuilt() {
    core.routeBuilt()
    refresh()
  }

  func routeFailed() {
    if core.routeFailed() { Toast.show(withText: VoltString("volt_resume_failed_text")) }
  }

  func planningClosed() { core.planningClosed() }

  func arrived() { core.arrived() }

  func keepRoute() { core.keepRoute() }

  func follow(_ left: VoltRemaining) {
    // Zeros say that the router knows nothing yet, not that the trip is over.
    guard left.km > 0 else { return }
    core.follow(remainingKm: left.km, remainingS: left.seconds)
  }
}

extension VoltTexts {
  /// « Reste 142 km · 2 h 10 · 1 recharge »; nil when nothing is known.
  static func left(_ card: PhoneResumeCard) -> String? {
    let km = card.remainingKm.map { max(0.1, $0.doubleValue) }
    let left = join([
      km.map { VoltString("volt_trip_km", $0 < 9.95 ? number($0) : "\(Int($0.rounded()))") },
      card.remainingS.map { duration($0.doubleValue) },
      card.charges > 0 ? VoltPlural("volt_trip_stops", Int(card.charges)) : nil,
    ])
    return left.isEmpty ? nil : VoltString("volt_resume_left", left)
  }

  /// The charge still open when the trip was interrupted; nil without one.
  static func charge(_ card: PhoneResumeCard) -> String? {
    guard card.chargeStartedAtMs > 0 else { return nil }
    let started = when(Date(timeIntervalSince1970: Double(card.chargeStartedAtMs) / 1000))
    return lines([VoltString("volt_resume_charge_started", started),
                  VoltString("volt_resume_charge_target", Int(card.chargeTargetPercent))])
  }

  static func interrupted(_ card: PhoneResumeCard, now: Date = Date()) -> String {
    VoltString("volt_resume_label_when", when(Date(timeIntervalSince1970: Double(card.interruptedAtMs) / 1000), now: now))
  }

  static func destination(_ card: PhoneResumeCard) -> String {
    card.destination ?? VoltString("volt_resume_unnamed")
  }
}
