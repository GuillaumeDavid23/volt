import Combine
import VoltEvCore

/// The fuel stops advised on the route being prepared, or why there is none.
final class TripRefuelView: TripAdviceView {
  private var subscription: AnyCancellable?

  init(garage: VoltVehicles = .shared) {
    super.init(identifier: "tripRefuel")
    subscription = garage.$trip.combineLatest(garage.refuel.$plan, garage.refuel.$hasPrices)
      .sink { [weak self] trip, plan, hasPrices in self?.show(trip, plan, hasPrices: hasPrices) }
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func show(_ trip: PhoneTrip?, _ plan: PhoneRefuelPlan?, hasPrices: Bool) {
    guard trip?.refuel == .needed else { return show(nil, status: nil, tone: .plain, choices: []) }
    guard let plan else {
      let status = hasPrices ? nil : VoltString("volt_fuel_no_list")
      return show(nil, status: status, tone: .plain, choices: [])
    }
    let stops = VoltTexts.lines(plan.stops.map { VoltTexts.advised($0) })
    let choices = plan.stops.isEmpty ? [] : [Choice(title: VoltString("volt_prep_open")) { VoltScreens.openTripFuel() }]
    show(stops, status: VoltTexts.coverage(plan), tone: .warning, choices: choices)
  }
}
