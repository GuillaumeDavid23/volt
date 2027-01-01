import VoltEvCore

/// The words of Android for the routes of a trip.
extension VoltTexts {
  struct RouteChange {
    let text: String
    /// Nil when it is neither better nor worse.
    let isGain: Bool?
  }

  /// « Le plus rapide »
  static func title(_ route: PhoneRoute) -> String {
    switch route.tag {
    case .fastest: VoltString("volt_trip_tag_fastest")
    case .fastestNoToll: VoltString("volt_trip_tag_fastest_no_toll")
    case .noToll: VoltString("volt_trip_tag_no_toll")
    case .cheapest: VoltString("volt_trip_tag_cheapest")
    case .fewestStops: VoltString("volt_trip_tag_fewest")
    case .toll: VoltString("volt_trip_tag_toll")
    case .shown: VoltString("volt_trip_card_shown")
    default: VoltString("volt_trip_card_other")
    }
  }

  /// « Par N 25 et D 929 · sans autoroute ». Nil when the map says nothing of it.
  static func way(_ route: PhoneRoute) -> String? {
    let via: String? = switch route.roads.count {
    case 0: nil
    case 1: VoltString("volt_trip_way_one", route.roads[0])
    default: VoltString("volt_trip_way_two", route.roads[0], route.roads[1])
    }
    let motorway: String? = switch route.motorway {
    case .none: VoltString("volt_trip_way_no_motorway")
    case .mostly: VoltString("volt_trip_way_motorway")
    default: nil
    }
    return via == nil && motorway == nil ? nil : join([via, motorway])
  }

  /// « arr. 18:53 · 17 % à l’arrivée »
  static func arrival(_ route: PhoneRoute, now: Date = Date()) -> String {
    let level = route.arrivalPercent.map { VoltString("volt_trip_arrival_soc", $0.intValue) }
    return join([VoltString("volt_a451_arrival", clock(after: route.totalS, now: now)), level])
  }

  /// « 2 recharges · 48 min de charge · environ 12,40 € · 312 km · sans péage »
  static func facts(_ route: PhoneRoute) -> String {
    let cost = route.euros.map { VoltString("volt_trip_card_cost", euros($0.doubleValue)) }
    let toll = switch route.toll {
    case .none: "volt_trip_alt_no_toll"
    case .tolled: "volt_trip_alt_toll"
    default: "volt_trip_alt_toll_unknown"
    }
    return join([
      route.hasChargesToPlan ? charges(route) : nil,
      route.charges > 0 ? VoltString("volt_prep_charge_time", duration(route.chargeS)) : nil,
      // A car without charges to plan says nothing of a price nobody gave.
      cost ?? (route.hasChargesToPlan ? VoltString("volt_trip_card_cost_unknown") : nil),
      VoltString("volt_trip_km", "\(route.km)"),
      VoltString(toll),
    ])
  }

  /// A route not built yet is an estimate, and says so.
  private static func charges(_ route: PhoneRoute) -> String {
    let count = route.charges == 0 ? VoltString("volt_trip_no_stop") : VoltPlural("volt_trip_stops", Int(route.charges))
    return route.isChecked ? count : VoltString("volt_trip_card_estimate", count)
  }

  /// Why the battery does not go to the end with the reserve. Nil when it does.
  static func energy(_ route: PhoneRoute) -> String? {
    switch route.energy {
    case .belowAtArrival: VoltString("volt_trip_card_below", Int(route.belowPercent), Int(route.reservePercent))
    case .belowAtCharger: VoltString("volt_trip_card_below_charger", Int(route.belowPercent), Int(route.reservePercent))
    case .unreachable: VoltString("volt_trip_card_infeasible")
    case .notKept: VoltString("volt_trip_card_not_kept")
    default: nil
    }
  }

  /// What to say before such a route is taken.
  static func warning(_ route: PhoneRoute) -> String? {
    switch route.energy {
    case .belowAtArrival: VoltString("volt_trip_choice_below", Int(route.belowPercent), Int(route.reservePercent))
    case .belowAtCharger: VoltString("volt_trip_choice_below_charger", Int(route.belowPercent), Int(route.reservePercent))
    case .unreachable: VoltString("volt_trip_card_infeasible")
    case .notKept: VoltString("volt_trip_choice_not_kept")
    default: nil
    }
  }

  /// Against the route shown, « équivalent » when nothing matters. Empty for the route shown itself.
  static func changes(_ route: PhoneRoute) -> [RouteChange] {
    guard let change = route.change else { return [] }
    var changes: [RouteChange] = []
    func add(_ value: Int, _ more: String, _ less: String, isGain: Bool?) {
      changes.append(RouteChange(text: VoltString(value > 0 ? more : less, abs(value)), isGain: isGain))
    }
    if let minutes = change.minutes?.intValue {
      add(minutes, "volt_trip_delta_min_more", "volt_trip_delta_min_less", isGain: minutes < 0)
    }
    if let addsToll = change.addsToll?.boolValue {
      changes.append(RouteChange(text: VoltString(addsToll ? "volt_trip_alt_toll" : "volt_trip_alt_no_toll"),
                                 isGain: !addsToll))
    }
    if let more = change.euros?.doubleValue {
      changes.append(RouteChange(text: VoltString(more > 0 ? "volt_trip_delta_eur_more" : "volt_trip_delta_eur_less",
                                                  euros(abs(more))), isGain: more < 0))
    }
    if let more = change.charges?.intValue {
      changes.append(RouteChange(text: VoltPlural(more > 0 ? "volt_trip_delta_stops_more" : "volt_trip_delta_stops_less",
                                                  abs(more)), isGain: more < 0))
    }
    if let km = change.km?.intValue { add(km, "volt_a451_km_more", "volt_a451_km_less", isGain: nil) }
    if let points = change.arrivalPoints?.intValue {
      changes.append(RouteChange(text: VoltPlural(points > 0 ? "volt_a451_soc_more" : "volt_a451_soc_less", abs(points)),
                                 isGain: points > 0))
    }
    return changes.isEmpty ? [RouteChange(text: VoltString("volt_trip_delta_same"), isGain: nil)] : changes
  }
}
