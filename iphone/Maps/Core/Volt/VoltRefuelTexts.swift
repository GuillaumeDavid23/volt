import VoltEvCore

/// The words of Android for the fuel stops (VoltFuelText.kt).
extension VoltTexts {
  static func name(_ stop: PhoneRefuelStop) -> String {
    stop.name ?? VoltString("volt_fuel_station")
  }

  /// « TotalEnergies, Ville dans 42 km »
  static func place(_ stop: PhoneRefuelStop) -> String {
    VoltString("volt_fuel_station_in", name(stop), VoltString("volt_assist_km", "\(stop.km)"))
  }

  /// « Plein conseillé : TotalEnergies, Ville dans 42 km · environ 6 € d’économie sur 40 l, détour payé »
  static func advised(_ stop: PhoneRefuelStop) -> String {
    join([
      VoltString("volt_fuel_advised", place(stop)),
      saving(stop),
      stop.tollUnknown ? VoltString("volt_fuel_toll_unknown") : nil,
      stop.hours.kind == .unknown ? VoltString("volt_fuel_hours_unknown") : nil,
    ])
  }

  /// « 1,729 €/l (Gazole), prix de moins de 24 h »
  static func price(_ stop: PhoneRefuelStop) -> String {
    guard let euros = stop.eurPerLiter?.doubleValue else { return VoltString("volt_fuel_price_unknown") }
    return price(euros, stop.fuel, days: Int(stop.priceDays))
  }

  static func price(_ euros: Double, _ fuel: EvFuelType, days: Int) -> String {
    let age = days < 1 ? VoltString("volt_fuel_price_today") : VoltPlural("volt_fuel_price_days", days)
    return VoltString("volt_fuel_price", String(format: "%.3f", locale: .current, euros), Self.fuel(fuel), age)
  }

  /// The price, the detour and the saving, then what is not certain.
  static func detail(_ stop: PhoneRefuelStop) -> String {
    let doubts = join([
      stop.accessToConfirm ? VoltString("volt_trip_access_to_confirm") : nil,
      hours(stop.hours, cardPump24h: stop.cardPump24h),
      stop.cardPump24h ? VoltString("volt_fuel_card_pump") : nil,
      stop.brandProbable.map { VoltString($0.boolValue ? "volt_fuel_brand_probable" : "volt_fuel_brand_unsure") },
      stop.tollUnknown ? VoltString("volt_fuel_toll_unknown") : nil,
    ])
    return lines([join([price(stop), detour(stop), saving(stop)]), doubts.isEmpty ? nil : doubts]) ?? ""
  }

  private static func detour(_ stop: PhoneRefuelStop) -> String {
    let time = duration(stop.detourS)
    return stop.detourKm < 1 ? VoltString("volt_fuel_detour", time) :
      VoltString("volt_fuel_detour_km", time, Int(stop.detourKm))
  }

  private static func saving(_ stop: PhoneRefuelStop) -> String? {
    stop.savingEur.map { VoltString("volt_fuel_saving", $0.intValue, Int(stop.liters)) }
  }

  static func hours(_ hours: PhoneHours, cardPump24h: Bool) -> String? {
    switch hours.kind {
    case .always: VoltString("volt_fuel_hours_always")
    case .ranges: VoltString("volt_fuel_hours", hours.text ?? "")
    case .closed: nil
    default: cardPump24h ? nil : VoltString("volt_fuel_hours_unknown")
    }
  }

  /// What to tell of a plan that is not known to lead to the destination.
  static func coverage(_ plan: PhoneRefuelPlan) -> String? {
    guard let reaches = plan.reachesEnd?.boolValue else { return VoltString("volt_fuel_tank_unknown") }
    return reaches ? nil : VoltString("volt_fuel_no_station")
  }

  /// How old the file is, apart from each price, and who publishes it.
  static func source(_ plan: PhoneRefuelPlan) -> String {
    let date = DateFormatter.localizedString(from: Date(timeIntervalSince1970: Double(plan.fetchedS)),
                                             dateStyle: .short, timeStyle: .short)
    return VoltString(plan.isOld ? "volt_fuel_file_old" : "volt_fuel_file", date, plan.attribution)
  }

  static func rank(_ rank: PhoneRefuelRank) -> String {
    switch rank {
    case .cheapest: VoltString("volt_fuel_rank_cheapest")
    case .fastest: VoltString("volt_fuel_rank_fastest")
    default: VoltString("volt_fuel_rank_recommended")
    }
  }
}
