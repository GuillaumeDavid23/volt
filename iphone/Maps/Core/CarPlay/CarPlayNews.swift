import CarPlay
import VoltEvCore

/// What is said over the map of the car during a guidance, one thing at a time: the arrival out of reach, a driving
/// question on the level, a charger reached, a driving alert, the entry of a danger zone, then an event of the road.
struct CarPlayNews {
  private enum Constants {
    static let duration: TimeInterval = 10
    static let question: TimeInterval = 60
    /// Lists may show no more in some cars.
    static let rows = 12
  }

  /// The worst arrival the driver has been told of.
  private var warnedArrival = PhoneArrivalKind.ok
  private var zoneEntries: Int32?
  /// Asked once for each stop.
  private var hasAsked = false
  private var offered: String?
  /// Whether the charge proposed was a real risk; nil without one.
  private var proposedRisk: Bool?
  private var busyUntil = Date.distantPast

  /// Null most of the time.
  mutating func next(_ garage: VoltVehicles, now: Date = Date()) -> CPNavigationAlert? {
    guard now >= busyUntil,
          let alert = charge(garage) ?? arrival(garage) ?? stop(garage.charge) ?? driving(garage) ?? zone(garage) ?? event(garage)
    else { return nil }
    busyUntil = now.addingTimeInterval(alert.duration)
    return alert
  }

  private mutating func arrival(_ garage: VoltVehicles) -> CPNavigationAlert? {
    guard let arrival = garage.arrival, arrival.kind.isWarning, arrival.kind.ordinal > warnedArrival.ordinal
    else { return nil }
    warnedArrival = arrival.kind
    return CarPlayEnergy.warning(arrival)
  }

  /// What became of the stop accepted, or a charge to add. Asked again only when the car may no longer arrive.
  private mutating func charge(_ garage: VoltVehicles) -> CPNavigationAlert? {
    if let notice = garage.enRoute.takeNoticeForCar() { return Self.alert(VoltTexts.notice(notice), nil) }
    guard let proposal = garage.enRoute.proposal else {
      proposedRisk = nil
      return nil
    }
    guard proposedRisk == nil || proposal.isRisk && proposedRisk == false else { return nil }
    proposedRisk = proposal.isRisk
    // It says the arrival too.
    if let kind = garage.arrival?.kind, kind.ordinal > warnedArrival.ordinal { warnedArrival = kind }
    let goOn = CPAlertAction(title: VoltString("volt_a6_go_on"), style: .cancel) { _ in garage.enRoute.goOn() }
    let add = CPAlertAction(title: VoltString("volt_a6_add_stop"), style: .default) { _ in garage.enRoute.add(proposal) }
    return CPNavigationAlert(titleVariants: [VoltTexts.title(proposal)], subtitleVariants: [VoltTexts.detail(proposal)],
                             image: nil, primaryAction: proposal.station == nil ? goOn : add,
                             secondaryAction: proposal.station == nil ? nil : goOn, duration: Constants.question)
  }

  private mutating func stop(_ charge: VoltCharge) -> CPNavigationAlert? { question(charge) ?? offer(charge) }

  private mutating func question(_ charge: VoltCharge) -> CPNavigationAlert? {
    guard let question = charge.question else {
      hasAsked = false
      return nil
    }
    guard !hasAsked else { return nil }
    hasAsked = true
    let level = CPAlertAction(title: VoltString(question.isAfterCharge ? "volt_a6_enter_level" : "volt_a6_change_level"),
                              style: .default) { _ in CarPlayService.shared.askLevel() }
    let other = question.isAfterCharge ?
      CPAlertAction(title: VoltString("volt_a6_not_charged"), style: .cancel) { _ in charge.no(question) } :
      CPAlertAction(title: VoltString("volt_a6_yes"), style: .default) { _ in charge.yes(question) }
    return CPNavigationAlert(titleVariants: [VoltTexts.question(question)], subtitleVariants: [], image: nil,
                             primaryAction: question.isAfterCharge ? level : other,
                             secondaryAction: question.isAfterCharge ? other : level, duration: Constants.question)
  }

  /// The charge started from the car goes on with the power and the target of the plan, and ends when the car leaves.
  private mutating func offer(_ charge: VoltCharge) -> CPNavigationAlert? {
    let offer = charge.offer
    defer { offered = offer?.name }
    guard let offer, offer.name != offered, !charge.isRunning, let power = offer.power else { return nil }
    let target = charge.target(planned: offer.targetPercent?.intValue ?? 0)
    let start = CPAlertAction(title: VoltString("volt_charge_start"), style: .default) { _ in
      if !charge.start(power, target: target) {
        CarPlayService.shared.askLevel { _ = charge.start(power, target: target) }
      }
    }
    return CPNavigationAlert(titleVariants: [VoltTexts.offer(offer)], subtitleVariants: [], image: nil,
                             primaryAction: start,
                             secondaryAction: CPAlertAction(title: L("cancel"), style: .cancel) { _ in },
                             duration: Constants.question)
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
