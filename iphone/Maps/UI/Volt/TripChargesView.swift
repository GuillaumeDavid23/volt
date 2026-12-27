import Combine
import VoltEvCore

/// The charges of the route being prepared: where the search is, what the driver must choose, and the way to every stop.
final class TripChargesView: TripAdviceView {
  private let charging: VoltCharging
  private var subscription: AnyCancellable?

  init(charging: VoltCharging = VoltVehicles.shared.charging) {
    self.charging = charging
    super.init(identifier: "tripCharges")
    subscription = charging.$plan.sink { [weak self] plan in
      guard let self else { return }
      // Work in progress is a plain line; only a real problem gets the color of a warning.
      let tone: Tone = plan.isWorking ? .working : plan.canStart ? .warning : .plain
      show(VoltTexts.summary(plan), status: VoltTexts.status(plan), tone: tone, choices: choices(plan))
    }
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func choices(_ plan: PhonePlan) -> [Choice] {
    let charging = charging
    switch plan.state {
    case .asksLevel:
      return [
        Choice(title: VoltString("volt_trip_ask_level"), isMain: true) { VoltScreens.openLevel() },
        Choice(title: VoltString("volt_trip_ask_full")) { charging.assumeFull() },
      ]
    case .noChargers:
      return [Choice(title: VoltString("volt_trip_stations_retry")) { charging.load() }]
    case .unreachable:
      return plan.firstCharger.map { first in
        [Choice(title: VoltTexts.firstCharger(first), isMain: true) { charging.goByFirstCharger() }]
      } ?? []
    case .ready:
      let hasPlan = !plan.stops.isEmpty || plan.offersTopUp
      let open = Choice(title: VoltString("volt_prep_open")) { VoltScreens.openTripPlan() }
      guard let stay = charging.stay else { return hasPlan ? [open] : [] }
      // Asked only when the answer changes the charges.
      let title = VoltString(stay.asks ? "volt_a6_ask_charge_there_unnamed" : "volt_stay_title")
      let say = Choice(title: title) { VoltScreens.openStay() }
      return hasPlan ? [open] + (stay.asks ? [say] : []) : [say]
    default: return []
    }
  }
}

extension PhonePlan {
  /// Whether arriving without the last short charge goes under the reserve: the driver may choose.
  var offersTopUp: Bool { topUp.map { $0.withoutPercent < reservePercent } ?? false }

  /// The energy of the route alone would contradict the plan: it counts no charge, nor the full battery supposed.
  var replacesRouteEnergy: Bool {
    switch state {
    case .none, .unreachable, .noChargers, .routeFailed: false
    case .ready: !stops.isEmpty || assumesFull
    default: true
    }
  }
}
