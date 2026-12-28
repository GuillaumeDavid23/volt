import VoltEvCore

/// The words of Android for the garage, the battery and the energy of a route.
enum VoltTexts {
  static func number(_ value: Double) -> String {
    let formatter = NumberFormatter()
    formatter.numberStyle = .decimal
    formatter.maximumFractionDigits = 1
    return formatter.string(from: NSNumber(value: value)) ?? "\(value)"
  }

  /// A figure typed with a comma or a dot; nil when it is not a number.
  static func typedNumber(_ text: String) -> Double? {
    Double(text.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: ",", with: "."))
  }

  static func kind(_ powertrain: EvPowertrain) -> String {
    switch powertrain {
    case .electric: VoltString("volt_garage_kind_electric")
    case .petrol: VoltString("volt_garage_kind_petrol")
    case .diesel: VoltString("volt_garage_kind_diesel")
    case .plugInHybrid: VoltString("volt_garage_kind_plugin")
    default: VoltString("volt_garage_kind_hybrid")
    }
  }

  static func fuel(_ fuel: EvFuelType) -> String {
    switch fuel {
    case .sp95: VoltString("volt_fuel_name_sp95")
    case .sp95E10: VoltString("volt_fuel_name_e10")
    case .sp98: VoltString("volt_fuel_name_sp98")
    case .e85: VoltString("volt_fuel_name_e85")
    case .lpg: VoltString("volt_fuel_name_lpg")
    default: VoltString("volt_fuel_name_diesel")
    }
  }

  static func heater(_ heater: EvHeaterKind) -> String {
    switch heater {
    case .heatPump: VoltString("volt_garage_heater_pump")
    case .resistive: VoltString("volt_garage_heater_resistive")
    default: VoltString("volt_garage_heater_unknown")
    }
  }

  static func hybrid(_ hybrid: EvHybridKind) -> String {
    switch hybrid {
    case .full: VoltString("volt_fuel_hybrid_full")
    case .mild: VoltString("volt_fuel_hybrid_mild")
    default: VoltString("volt_fuel_hybrid_unknown")
    }
  }

  static func origin(_ origin: EvProvenance?) -> String {
    switch origin {
    case .measured?: VoltString("volt_provenance_measured")
    case .manufacturer?: VoltString("volt_provenance_manufacturer")
    case .provider?: VoltString("volt_provenance_provider")
    case .manual?: VoltString("volt_provenance_manual")
    case .estimated?: VoltString("volt_provenance_estimated")
    case .simulated?: VoltString("volt_provenance_simulated")
    default: VoltString("volt_provenance_unknown")
    }
  }

  /// « Électrique · batterie 46,3 kWh (constructeur) · 16 kWh/100 km (estimation) »
  static func describe(_ vehicle: PhoneVehicle) -> String {
    let figures: [(PhoneField, String)] = [
      (.usableKwh, "volt_garage_battery_line"),
      (.kwhPer100km, "volt_garage_ev_consumption_line"),
      (.litersPer100km, "volt_garage_fuel_consumption_line"),
    ]
    let known = figures.compactMap { field, key in
      vehicle.figure(field: field).map { VoltString(key, number($0.value), origin($0.origin)) }
    }
    return join([kind(vehicle.powertrain)] + (known.isEmpty ? [VoltString("volt_garage_no_figures")] : known))
  }

  /// « Essence · CLIO (91ch) · 6,4 l/100 km »
  static func describe(_ choice: PhoneChoice) -> String {
    join([
      kind(choice.powertrain),
      choice.variant,
      choice.usableKwh.map { VoltString("volt_picker_kwh", number($0.doubleValue)) },
      choice.detailed ? VoltString("volt_picker_detailed") : nil,
      choice.detailed ? nil : choice.maxDcKw.map { VoltString("volt_picker_dc", number($0.doubleValue)) },
      choice.litersPer100km.map { VoltString("volt_picker_liters", number($0.doubleValue)) },
    ])
  }

  static func learning(_ vehicle: PhoneVehicle) -> String {
    let confidence: String
    switch vehicle.learningConfidence {
    case .low: confidence = VoltString("volt_garage_learning_low")
    case .medium: confidence = VoltString("volt_garage_learning_medium")
    case .high: confidence = VoltString("volt_garage_learning_high")
    default: return VoltString("volt_garage_learning_none")
    }
    let gap = Int(vehicle.learnedPercent)
    return VoltString("volt_garage_learning_state", Int(vehicle.learnedTrips), Int(vehicle.learnedKm),
                      gap > 0 ? "+\(gap)" : "\(gap)", confidence)
  }

  // MARK: - Level

  static func percent(_ value: Int) -> String {
    VoltString("volt_percent", value)
  }

  /// « il y a 5 min », « hier à 18:40 »
  static func when(_ date: Date, now: Date = Date()) -> String {
    let minutes = Int(now.timeIntervalSince(date) / 60)
    if minutes < 1 { return VoltString("volt_finhome_when_now") }
    if minutes < 60 { return VoltString("volt_finhome_when_min", minutes) }
    let time = DateFormatter.localizedString(from: date, dateStyle: .none, timeStyle: .short)
    let calendar = Calendar.current
    if calendar.isDate(date, inSameDayAs: now) { return VoltString("volt_finhome_when_today", time) }
    if let yesterday = calendar.date(byAdding: .day, value: -1, to: now), calendar.isDate(date, inSameDayAs: yesterday) {
      return VoltString("volt_finhome_when_yesterday", time)
    }
    let day = DateFormatter.localizedString(from: date, dateStyle: .short, timeStyle: .none)
    return VoltString("volt_finhome_when_date", day, time)
  }

  /// Where the battery level comes from, and since when: « Saisi il y a 15 min ».
  static func state(_ level: PhoneLevel, now: Date = Date()) -> String {
    let since = when(Date(timeIntervalSince1970: Double(level.sourceTimeMs) / 1000), now: now)
    switch level.state {
    case .measuredObd2: return VoltString("volt_finhome_state_obd")
    case .measuredCar: return VoltString("volt_finhome_state_when", VoltString("volt_finhome_state_car"), since)
    case .manual: return VoltString("volt_finhome_manual_when", since)
    case .estimated: return VoltString("volt_finhome_estimated_when", since)
    case .simulated: return VoltString("volt_finhome_state_simulated")
    case .oldToConfirm: return VoltString("volt_finhome_state_old")
    default: return VoltString("volt_finhome_set_level")
    }
  }

  static func liters(_ figure: PhoneFigure) -> String {
    VoltString("volt_nav_fuel_liters", Int(figure.value.rounded()))
  }

  /// The energy left, or the word that asks for it: a battery first, else a tank.
  static func left(_ level: PhoneLevel, in vehicle: PhoneVehicle) -> String {
    let known = vehicle.powertrain.hasBattery ? level.percent.map { percent($0.intValue) } : level.fuelLiters.map(liters)
    return known ?? VoltString("volt_home_level_enter")
  }

  /// « 190 km · Saisi il y a 15 min »
  static func detail(_ level: PhoneLevel, in vehicle: PhoneVehicle) -> String {
    guard vehicle.powertrain.hasBattery else {
      guard let tank = level.fuelLiters else { return VoltString("volt_fuel_missing_level") }
      return withRange(level.fuelRangeKm, origin(tank.origin))
    }
    let tank = vehicle.powertrain.burnsFuel ? level.fuelLiters.map(liters) : nil
    return withRange(level.rangeKm, join([tank, state(level)]))
  }

  private static func withRange(_ km: NSNumber?, _ state: String) -> String {
    km.map { VoltString("volt_home_range_and_state", $0.intValue, state) } ?? state
  }

  // MARK: - Route

  /// « 31 % à l’arrivée (estimation) »
  static func arrival(_ arrival: PhoneArrival) -> String {
    switch arrival.kind {
    case .insufficient: VoltString("volt_nav_battery_insufficient", "")
    case .low: VoltString("volt_nav_battery_low", "", Int(arrival.percent))
    // The level then depends on the charges: no figure.
    case .chargesPlanned: VoltString("volt_nav_battery_charging_planned", "")
    default: VoltString("volt_nav_battery_arrival", "", Int(arrival.percent))
    }
  }

  /// What the route takes, then what to do about it. Nil when nothing can be said.
  static func trip(_ trip: PhoneTrip, of vehicle: PhoneVehicle) -> String? {
    let lines: [String?] = vehicle.powertrain.burnsFuel ? fuelLines(trip, of: vehicle) : batteryLines(trip)
    let known = lines.compactMap { $0 }
    return known.isEmpty ? nil : known.joined(separator: "\n")
  }

  private static func batteryLines(_ trip: PhoneTrip) -> [String?] {
    let use = trip.kwh.map { VoltString("volt_garage_approx", "\(number($0.doubleValue)) kWh") }
    guard let start = trip.departurePercent, let end = trip.arrival else {
      return [join([use, VoltString("volt_nav_soc_unknown")])]
    }
    return [arrival(end), join([use, "\(VoltString("volt_vehicle_battery")) \(percent(start.intValue))"])]
  }

  private static func fuelLines(_ trip: PhoneTrip, of vehicle: PhoneVehicle) -> [String?] {
    let isPlugIn = vehicle.powertrain == .plugInHybrid
    var lines: [String?] = []
    if let liters = trip.liters, liters.doubleValue > 0, let average = trip.litersPer100km {
      lines.append(VoltString("volt_fuel_trip", number(liters.doubleValue), number(average.doubleValue)))
    }
    if isPlugIn { lines.append(plugInLine(trip, of: vehicle)) }
    if trip.asksConsumption {
      lines.append(VoltString(isPlugIn ? "volt_fuel_plug_in_missing_consumption" : "volt_fuel_missing_consumption"))
    } else if trip.asksFuelLevel {
      lines.append(VoltString("volt_fuel_missing_level"))
    }
    switch trip.refuel {
    case .needed where trip.refuelWithinKm > 0:
      lines.append(VoltString("volt_fuel_refuel", Int(trip.refuelWithinKm), Int(trip.reserveKm)))
    case .needed: lines.append(VoltString("volt_fuel_refuel_now"))
    case .notNeeded: lines.append(trip.fuelRangeKm.map { VoltString("volt_fuel_range", $0.intValue) })
    default: break
    }
    return lines
  }

  private static func plugInLine(_ trip: PhoneTrip, of vehicle: PhoneVehicle) -> String {
    if vehicle.figure(field: .usableKwh) == nil { return VoltString("volt_fuel_plug_in_no_capacity") }
    if trip.departurePercent == nil { return VoltString("volt_fuel_plug_in_no_level") }
    guard let kwh = trip.kwh else { return VoltString("volt_fuel_plug_in_empty") }
    let use = number(kwh.doubleValue)
    guard (trip.liters?.doubleValue ?? 0) == 0, let arrival = trip.arrival else {
      return VoltString("volt_fuel_plug_in_both", use)
    }
    return VoltString("volt_fuel_plug_in_battery", use, Int(arrival.percent))
  }

  /// Which weather the estimate counts on: MET Norway asks to be named beside its data.
  static func weather(_ trip: PhoneTrip, online: Bool) -> String? {
    let source: String
    switch trip.weather {
    case .forecast?: source = VoltString("volt_weather_source_forecast")
    case .cachedForecast?: source = VoltString("volt_weather_source_cached")
    case .seasonalDefault?: source = VoltString("volt_weather_source_seasonal")
    default: return nil
    }
    return online ? source : VoltString("volt_weather_source_offline", source)
  }

  static func join(_ parts: [String?]) -> String {
    parts.compactMap { $0 }.joined(separator: " · ")
  }
}
