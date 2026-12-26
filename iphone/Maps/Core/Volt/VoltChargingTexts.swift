import VoltEvCore

/// The words of Android for the charges of a trip and the chargers.
extension VoltTexts {
  static func duration(_ seconds: Double) -> String {
    DurationFormatter.routingDurationString(from: seconds)
  }

  static func clock(after seconds: Double, now: Date = Date()) -> String {
    DateFormatter.localizedString(from: now.addingTimeInterval(seconds), dateStyle: .none, timeStyle: .short)
  }

  static func euros(_ value: Double) -> String {
    let formatter = NumberFormatter()
    formatter.numberStyle = .currency
    formatter.currencyCode = "EUR"
    return formatter.string(from: NSNumber(value: value)) ?? "\(number(value)) €"
  }

  static func name(_ station: PhoneStation) -> String {
    station.name ?? VoltString("volt_charger_generic_name")
  }

  // MARK: - Plan

  /// Where the preparation is, or what the driver must know before starting. Nil when all is well.
  static func status(_ plan: PhonePlan) -> String? {
    switch plan.state {
    case .routing: return VoltString("volt_trip_routing")
    case .loadingChargers:
      return lines([VoltString("volt_trip_waiting_stations"), VoltString("volt_trip_start_after_check")])
    case .checking: return VoltString("volt_trip_checking")
    case .searching: return VoltString("volt_trip_searching")
    case .finalizing: return VoltString("volt_trip_finalizing")
    case .asksLevel: return VoltString("volt_trip_ask_text")
    case .unreachable:
      return lines([VoltString("volt_trip_unreachable"), VoltString("volt_trip_unreachable_hint"),
                    VoltString("volt_trip_start_anyway")])
    case .noChargers: return lines([VoltString("volt_trip_stations_error"), VoltString("volt_trip_start_anyway")])
    case .routeFailed: return lines([VoltString("volt_trip_route_failed"), VoltString("volt_trip_start_anyway")])
    case .ready:
      return lines([
        plan.replacementReverted ? VoltString("volt_replace_reverted") : nil,
        plan.lowFirstLegPercent.map { VoltString("volt_trip_low_first_leg", $0.intValue) },
        plan.isTight ? VoltString("volt_trip_tight") : nil,
      ])
    default: return nil
    }
  }

  /// « 2 recharges · 48 min de charge », then « 14 % à l’arrivée ».
  static func summary(_ plan: PhonePlan) -> String? {
    if plan.state == .asksLevel { return VoltString("volt_trip_ask_title") }
    guard plan.state == .ready, let arrival = plan.arrivalPercent?.intValue else { return nil }
    let level = VoltString(plan.assumesFull ? "volt_trip_arrival_soc_assumed" : "volt_trip_arrival_soc", arrival)
    guard !plan.stops.isEmpty else { return plan.assumesFull ? level : nil }
    let time = VoltString("volt_prep_charge_time", duration(plan.chargeS))
    return lines([join([VoltPlural("volt_trip_stops", plan.stops.count), time]), level])
  }

  static func firstCharger(_ first: PhoneFirstCharger) -> String {
    VoltString("volt_trip_first_charger", name(first.station), Int(first.km))
  }

  static func topUpTitle(_ topUp: PhoneTopUp, reserve: Int) -> String {
    let without = max(Int(topUp.withoutPercent), 0)
    if !topUp.optional {
      return without > 0 ? VoltString("volt_topup_title_needed", without) : VoltString("volt_topup_title_needed_empty")
    }
    guard topUp.kept else { return VoltString("volt_topup_title_below", without, reserve) }
    let km = topUp.kmBeforeArrival < 10 ? number(topUp.kmBeforeArrival) : "\(Int(topUp.kmBeforeArrival.rounded()))"
    return VoltString("volt_topup_title_kept", VoltString("volt_assist_km", km), reserve)
  }

  static func topUpSkip(_ topUp: PhoneTopUp) -> String {
    VoltString("volt_topup_direct", max(Int(topUp.withoutPercent), 0))
  }

  static func topUpKeep(_ topUp: PhoneTopUp) -> String {
    VoltString("volt_topup_keep", topUp.name ?? VoltString("volt_charger_generic_name"), duration(topUp.extraS),
               Int(topUp.withPercent))
  }

  // MARK: - Stop

  /// « 180 km · arr. 18:53 · 14 % → 72 % »
  static func line(_ stop: PhoneStop, now: Date = Date()) -> String {
    let levels = VoltString("volt_prep_soc_range", Int(stop.arrivalPercent), Int(stop.departurePercent))
    guard let reach = stop.reachS else { return join([VoltString("volt_assist_km", "\(stop.km)"), levels]) }
    return VoltString("volt_trip_charge_line", Int(stop.km), clock(after: reach.doubleValue, now: now),
                      Int(stop.arrivalPercent), Int(stop.departurePercent))
  }

  /// « Recharge 45 min · ≈ 13,80 € à la borne »
  static func charge(_ stop: PhoneStop) -> String {
    guard stop.departurePercent > stop.arrivalPercent else {
      return VoltString("volt_trip_stop_no_charge", Int(stop.arrivalPercent))
    }
    return join([
      VoltString("volt_trip_charge_time", duration(stop.chargeS)),
      cost(stop),
      stop.accessToConfirm ? VoltString("volt_trip_access_to_confirm") : nil,
    ])
  }

  private static func cost(_ stop: PhoneStop) -> String? {
    switch stop.costKind {
    case .published: VoltString("volt_trip_stop_cost_published", euros(stop.euros))
    case .publishedWithFees: VoltString("volt_trip_stop_cost_partial", euros(stop.euros))
    case .estimated: VoltString("volt_trip_stop_cost", euros(stop.euros))
    default: nil
    }
  }

  /// What to know before going: the last report, never a promise, then the hours the operator declared.
  static func beforeGoing(_ stop: PhoneStop) -> [String] {
    let hours: String? = if stop.closedThen {
      stop.hours?.text.map { VoltString("volt_charger_closed_then", $0) } ?? VoltString("volt_charger_closed_that_day")
    } else {
      stop.hours.map(self.hours)
    }
    return [report(stop.report), hours].compactMap { $0 }
  }

  static func report(_ report: PhoneReport, now: Date = Date()) -> String {
    let since = when(Date(timeIntervalSince1970: Double(report.timeMs) / 1000), now: now)
    switch report.kind {
    case .free: return VoltString("volt_trip_availability_free", since)
    case .busy: return VoltString("volt_trip_availability_busy", since)
    case .outOfService: return VoltString("volt_trip_availability_out", since)
    case .tooOld: return VoltString("volt_trip_availability_too_old", since)
    case .tooFarAhead: return VoltString("volt_trip_availability_too_far")
    default: return VoltString("volt_charger_availability_unknown")
    }
  }

  static func hours(_ hours: PhoneHours) -> String {
    switch hours.kind {
    case .always: VoltString("volt_charger_hours_always")
    case .closed: VoltString("volt_charger_hours_closed_today")
    case .ranges: VoltString("volt_charger_hours", hours.text ?? "")
    default: VoltString("volt_charger_hours_unknown")
    }
  }

  /// Power, operator, number of points and payment, as the open data gives them.
  static func facts(_ station: PhoneStation) -> [String] {
    [
      station.powerKw > 0 ? VoltString("volt_trip_station_power", Int(station.powerKw.rounded())) : nil,
      station.network ?? VoltString("volt_charger_network_unknown"),
      station.points.map { "\(VoltString("volt_charger_points_label")) : \($0.intValue)" },
      payment(station),
      station.pricing,
    ].compactMap { $0 }
  }

  private static func payment(_ station: PhoneStation) -> String? {
    station.cardPayment.map { VoltString($0.boolValue ? "volt_charger_card_yes" : "volt_charger_card_no") }
  }

  // MARK: - Replacement

  /// « Aire de X · Ionity · 350 kW »
  static func title(_ choice: PhoneReplacement) -> String {
    let station = choice.station
    let network = station.network.flatMap { name(station).contains($0) ? nil : $0 }
    return join([name(station), network, VoltString("volt_charger_power_kw", "\(Int(station.powerKw.rounded()))")])
  }

  /// « +3 min · ≈ 12,40 € · détour 1 km »
  static func detail(_ choice: PhoneReplacement, drivesTesla: Bool) -> String {
    let time = if abs(choice.extraS) < 60 {
      VoltString("volt_replace_same_time")
    } else {
      VoltString(choice.extraS > 0 ? "volt_replace_more_time" : "volt_replace_less_time", duration(abs(choice.extraS)))
    }
    return join([
      time,
      choice.euros.map { VoltString("volt_replace_cost", euros($0.doubleValue)) },
      choice.detourKm > 0 ? VoltString("volt_replace_detour", Int(choice.detourKm)) : nil,
      choice.keepsOthers ? nil : VoltString("volt_replace_replans"),
      choice.closedThen ? VoltString("volt_charger_closed_that_day") : nil,
      choice.needsTeslaApp && !drivesTesla ? VoltString("volt_replace_tesla") : nil,
    ])
  }

  // MARK: - Charger

  static func title(_ charger: PhoneCharger) -> String {
    charger.isAtPlace ? VoltString("volt_charger_here") : VoltString("volt_charger_nearby", Int(charger.meters))
  }

  /// « 350 kW · Recharge ultra-rapide, maximum de la station »
  static func power(_ charger: PhoneCharger) -> String {
    let kind: String
    switch charger.powerClass {
    case .normal: kind = VoltString("volt_charger_class_normal")
    case .fast: kind = VoltString("volt_charger_class_fast")
    case .ultraFast: kind = VoltString("volt_charger_class_ultra")
    default: return VoltString("volt_charger_class_unknown")
    }
    return join([VoltString("volt_charger_power_kw", number(charger.station.powerKw)), kind])
  }

  /// Whether the car can charge there, and the most it takes: the maximum of the station is not what the car gets.
  static func fit(_ charger: PhoneCharger, car: String) -> [String] {
    guard let fits = charger.fitsVehicle?.boolValue else { return [VoltString("volt_charger_connectors_unknown")] }
    guard fits else { return [VoltString("volt_charger_incompatible", car)] }
    let limits = charger.station.connectors
      .compactMap { connector in charger.vehicleLimitKw(connector: connector).map { (connector, $0.doubleValue) } }
      .sorted { $0.1 > $1.1 }
      .map { VoltString("volt_charger_vehicle_limit_item", number($0.1), connector($0.0)) }
    let limit = limits.isEmpty ? nil : VoltString("volt_charger_vehicle_limit", car, join(limits))
    return [VoltString("volt_charger_compatible", car), limit].compactMap { $0 }
  }

  static func connector(_ connector: EvConnector) -> String {
    switch connector {
    case .type2: VoltString("volt_connector_type2")
    case .ccs: VoltString("volt_connector_ccs")
    default: VoltString("volt_connector_chademo")
    }
  }

  /// The other stations around, each with its operator, its power and its distance.
  static func others(_ charger: PhoneCharger, shown: Int = 3) -> String? {
    guard !charger.others.isEmpty else { return nil }
    let stations = charger.others.prefix(shown).map { other in
      let station = other.station
      let power = station.powerKw > 0 ? number(station.powerKw) : VoltString("volt_value_unknown")
      return VoltString("volt_charger_other_line", station.network ?? name(station), power, Int(other.meters))
    }
    return lines([VoltPlural("volt_charger_others", charger.others.count)] + stations)
  }

  static func source(_ date: String?) -> String {
    date.map { VoltString("volt_charger_source_dated", $0) } ?? VoltString("volt_charger_source")
  }

  static func lines(_ parts: [String?]) -> String? {
    let known = parts.compactMap { $0 }
    return known.isEmpty ? nil : known.joined(separator: "\n")
  }
}
