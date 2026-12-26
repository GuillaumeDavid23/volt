import CarPlay
import VoltEvCore

/// What is said over the map of the car during a guidance, one thing at a time: the arrival out of reach, a driving
/// alert, the entry of a danger zone, then an event of the road.
struct CarPlayNews {
  private enum Constants {
    static let duration: TimeInterval = 10
    /// Lists may show no more in some cars.
    static let rows = 12
  }

  /// The worst arrival the driver has been told of.
  private var warnedArrival = PhoneArrivalKind.ok
  private var zoneEntries: Int32?
  private var busyUntil = Date.distantPast

  /// Null most of the time.
  mutating func next(_ garage: VoltVehicles, now: Date = Date()) -> CPNavigationAlert? {
    guard now >= busyUntil, let alert = arrival(garage) ?? driving(garage) ?? zone(garage) ?? event(garage)
    else { return nil }
    busyUntil = now.addingTimeInterval(Constants.duration)
    return alert
  }

  private mutating func arrival(_ garage: VoltVehicles) -> CPNavigationAlert? {
    guard let arrival = garage.arrival, arrival.kind.isWarning, arrival.kind.ordinal > warnedArrival.ordinal
    else { return nil }
    warnedArrival = arrival.kind
    return CarPlayEnergy.warning(arrival)
  }

  private func driving(_ garage: VoltVehicles) -> CPNavigationAlert? {
    guard let alert = garage.driving.takeAlertForCar() else { return nil }
    switch alert.kind {
    // Said by the warning on the arrival, or by the end of the trip.
    case .chargeNeeded, .chargeRecommended, .chargeAdvised, .arrived: return nil
    default: return Self.alert(VoltTexts.title(alert), VoltTexts.detail(alert))
    }
  }

  private mutating func zone(_ garage: VoltVehicles) -> CPNavigationAlert? {
    let assist = garage.driving.assist
    let isNew = assist.zoneEntries != zoneEntries ?? 0
    zoneEntries = assist.zoneEntries
    guard isNew, let text = VoltTexts.zone(assist.zoneLeftM?.doubleValue) else { return nil }
    return Self.alert(text, nil)
  }

  private func event(_ garage: VoltVehicles) -> CPNavigationAlert? {
    garage.traffic.nextAlert().map(Self.alert)
  }

  /// The licence of the data asks for its source wherever an event is shown.
  static func alert(_ event: PhoneRoadEvent) -> CPNavigationAlert {
    alert(VoltTexts.title(event), "\(VoltTexts.state(event))\n\(VoltTexts.attribution(event))")
  }

  private static func alert(_ title: String, _ detail: String?) -> CPNavigationAlert {
    CPNavigationAlert(titleVariants: [title], subtitleVariants: detail.map { [$0] } ?? [], image: nil,
                      primaryAction: CPAlertAction(title: L("ok"), style: .cancel) { _ in },
                      secondaryAction: nil, duration: Constants.duration)
  }

  static func eventsTemplate(_ events: [PhoneRoadEvent]) -> CPListTemplate {
    let rows = events.prefix(Constants.rows).map { event in
      CPListItem(text: "\(VoltTexts.title(event)) · \(VoltTexts.state(event))", detailText: VoltTexts.attribution(event))
    }
    let template = CPListTemplate(title: VoltString("volt_car_events"),
                                  sections: rows.isEmpty ? [] : [CPListSection(items: rows)])
    template.emptyViewTitleVariants = [VoltString("volt_car_events_none")]
    return template
  }
}
