import CarPlay
import VoltEvCore

/// The energy of the route in the car: what is left on arrival, and the level of the battery or of the tank, which the
/// driver can give there.
enum CarPlayEnergy {
  private static let choices = 10 // A car may show no more than 12 rows.

  /// Beside the preview of the route. Nil without a car in the garage: it is added on the phone.
  static func button(trip: PhoneTrip?, plan: PhonePlan, vehicle: PhoneVehicle?,
                     action: @escaping () -> Void) -> CPBarButton? {
    guard let vehicle, let title = title(plan) ?? trip.map({ title($0, of: vehicle) }) else { return nil }
    return CPBarButton(title: title) { _ in action() }
  }

  /// « 2 recharges ». Nil when the energy of the route says enough.
  static func title(_ plan: PhonePlan) -> String? {
    guard plan.replacesRouteEnergy else { return nil }
    if let arrival = plan.arrivalPercent?.intValue, plan.state == .ready, plan.stops.isEmpty {
      return VoltString("volt_car_prep_arrival", arrival)
    }
    return plan.stops.isEmpty ? VoltString("volt_vehicle_battery") : VoltPlural("volt_trip_stops", plan.stops.count)
  }

  /// The charges of the trip, then the way to change the level they were planned from.
  static func chargesTemplate(_ plan: PhonePlan, onLevel: @escaping () -> Void) -> CPListTemplate {
    // A car may show no more than 12 rows: the last one is for the level.
    let charges = plan.stops.prefix(choices).map { stop in
      CPListItem(text: VoltTexts.name(stop.station), detailText: "\(VoltTexts.line(stop)) · \(VoltTexts.charge(stop))")
    }
    let level = CPListItem(text: VoltString("volt_trip_ask_level"),
                           detailText: plan.departurePercent.map { VoltString("volt_trip_start_line", $0.intValue) })
    level.handler = { _, completion in
      completion()
      onLevel()
    }
    let notes = VoltTexts.lines([VoltTexts.summary(plan), VoltTexts.status(plan)])
    return CPListTemplate(title: VoltString("volt_trip_timeline_title"), sections: [
      CPListSection(items: charges, header: notes?.replacingOccurrences(of: "\n", with: " · "), sectionIndexTitle: nil),
      CPListSection(items: [level]),
    ])
  }

  /// Why the guidance cannot start yet.
  static func waiting(_ plan: PhonePlan) -> String {
    (plan.isWorking ? VoltTexts.status(plan) : nil) ?? VoltString("volt_carplay_calculating")
  }

  static func title(_ trip: PhoneTrip, of vehicle: PhoneVehicle) -> String {
    guard vehicle.powertrain.hasBattery else {
      return trip.refuel == .needed ? "⚠ \(VoltString("volt_fuel_tank_left"))" : VoltString("volt_fuel_tank_left")
    }
    guard let arrival = trip.arrival else { return VoltString("volt_vehicle_battery") }
    switch arrival.kind {
    case .insufficient: return "⚠ \(VoltString("volt_vehicle_battery"))"
    case .low: return "⚠ \(VoltString("volt_car_prep_arrival", Int(arrival.percent)))"
    default: return VoltString("volt_car_prep_arrival", Int(arrival.percent))
    }
  }

  /// What the route takes, above the levels to choose from.
  static func levelTemplate(garage: VoltVehicles, vehicle: PhoneVehicle, onChosen: @escaping () -> Void) -> CPListTemplate {
    let plan = garage.charging.plan
    let known = plan.replacesRouteEnergy || !plan.canStart ? VoltTexts.lines([VoltTexts.summary(plan), VoltTexts.status(plan)]) :
      garage.trip.flatMap { VoltTexts.trip($0, of: vehicle) }
    let text = known?.replacingOccurrences(of: "\n", with: " · ")
    let isBattery = vehicle.powertrain.hasBattery
    let tank = isBattery ? nil : vehicle.figure(field: .tankLiters)
    let items: [CPListItem] = !isBattery && tank == nil ? [] : (1 ... choices).reversed().map { step in
      let item = CPListItem(text: VoltTexts.percent(step * 100 / choices),
                            detailText: tank.map { VoltString("volt_nav_fuel_liters", Int(($0.value * Double(step) / Double(choices)).rounded())) })
      item.handler = { _, completion in
        if let tank {
          garage.enterFuel(tank.value * Double(step) / Double(choices), in: vehicle)
        } else {
          garage.enterLevel(step * 100 / choices)
        }
        completion()
        onChosen()
      }
      return item
    }
    let kind = VoltString(isBattery ? "volt_vehicle_battery" : "volt_fuel_tank_left")
    let template = CPListTemplate(title: "\(kind) · \(VoltTexts.left(garage.level, in: vehicle))",
                                  sections: [CPListSection(items: items, header: text, sectionIndexTitle: nil)])
    template.emptyViewTitleVariants = [text ?? VoltString("volt_fuel_missing_level")]
    return template
  }

  /// Said once in a guidance: the destination has got out of reach, or nearly.
  static func warning(_ arrival: PhoneArrival) -> CPNavigationAlert {
    CPNavigationAlert(titleVariants: [VoltTexts.arrival(arrival)],
                      subtitleVariants: [],
                      image: nil,
                      primaryAction: CPAlertAction(title: L("ok"), style: .cancel) { _ in },
                      secondaryAction: nil,
                      duration: 10)
  }
}
