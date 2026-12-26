import VoltEvCore

/// The words of Android for the events of the road, the danger zones and the driving alerts (VoltRoadEventText.kt,
/// TrafficCenter.kt, SpeedAssistCenter.kt and DrivingAlertText.kt).
extension VoltTexts {
  // MARK: - Events of the road

  static func label(_ event: PhoneRoadEvent) -> String {
    switch event.kind {
    case .closure: VoltString("volt_traffic_closure")
    case .lanes: VoltString("volt_traffic_lanes")
    case .roadworks: VoltString("volt_traffic_roadworks")
    case .accident: VoltString("volt_traffic_accident")
    case .obstruction: VoltString("volt_traffic_obstruction")
    case .queue: VoltString("volt_traffic_queue")
    case .speed: VoltString("volt_traffic_speed")
    case .weather: VoltString("volt_traffic_weather")
    case .winter: VoltString("volt_traffic_winter")
    case .diversion: VoltString("volt_traffic_diversion")
    default: VoltString("volt_traffic_other")
    }
  }

  /// « Travaux · A28 »
  static func title(_ event: PhoneRoadEvent) -> String {
    event.road.isEmpty ? label(event) : join([label(event), event.road])
  }

  /// « dans 12 km · Confirmé · Sens de circulation non vérifié »
  static func state(_ event: PhoneRoadEvent) -> String {
    let sure: String = switch event.shown {
    case .confirmed: VoltString("volt_a6_event_confirmed")
    case .planned: VoltString("volt_a6_event_planned", eventTime(event.startMs))
    case .stale: VoltString("volt_a6_event_stale")
    default: VoltString("volt_a6_event_unconfirmed")
    }
    let side: String? = switch event.side {
    case .same: nil
    case .opposite: VoltString("volt_a6_event_other_way")
    default: VoltString("volt_a6_event_direction")
    }
    return join([VoltString("volt_a6_event_distance", kilometers(event)), sure, side])
  }

  static func attribution(_ event: PhoneRoadEvent) -> String {
    event.attribution(time: eventTime(event.observedMs))
  }

  /// The nearest event, and how many follow it.
  static func banner(_ events: [PhoneRoadEvent]) -> String? {
    guard let next = events.first else { return nil }
    let what: String = switch next.shown {
    case .unconfirmed: VoltString("volt_traffic_unconfirmed", label(next))
    case .planned: VoltString("volt_traffic_planned", label(next))
    default: label(next)
    }
    let road = next.road.isEmpty ? "" : " · \(next.road)"
    let text = VoltString("volt_traffic_banner_by", what, kilometers(next), road, next.producer, clock(next.seenMs))
    return events.count > 1 ? VoltString("volt_traffic_banner_more", text, events.count - 1) : text
  }

  static func avoided(_ closures: PhoneAvoidedClosures) -> String {
    let time = closures.seenMs > 0 ? [clock(closures.seenMs)] : []
    let detail = (closures.roads + ["Bison Futé"] + time).joined(separator: ", ")
    return VoltString("volt_traffic_route_avoids_closure", detail)
  }

  private static func kilometers(_ event: PhoneRoadEvent) -> String {
    "\(max(Int(event.aheadKm.rounded()), 1))"
  }

  private static func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

  private static func clock(_ ms: Int64) -> String {
    DateFormatter.localizedString(from: date(ms), dateStyle: .none, timeStyle: .short)
  }

  /// With its day unless it is today.
  private static func eventTime(_ ms: Int64) -> String {
    guard ms > 0 else { return VoltString("volt_a6_event_no_time") }
    if Calendar.current.isDateInToday(date(ms)) { return clock(ms) }
    return DateFormatter.localizedString(from: date(ms), dateStyle: .short, timeStyle: .short)
  }

  // MARK: - Danger zones

  /// Nil outside of a zone.
  static func zone(_ meters: Double?) -> String? {
    meters.map { VoltString("volt_assist_banner", length($0, "volt_assist_km", "volt_assist_m", language: nil)) }
  }

  static func spokenZone(_ meters: Double) -> String {
    let language = spokenLanguage
    let length = length(meters, "volt_assist_km_spoken", "volt_assist_m_spoken", language: language)
    return VoltString("volt_assist_spoken_zone", language: language, length)
  }

  static func spokenLimit(_ kmh: Int) -> String {
    VoltString("volt_assist_spoken_overspeed", language: spokenLanguage, kmh)
  }

  /// The zones only exist in France: always in metres.
  private static func length(_ meters: Double, _ km: String, _ m: String, language: String?) -> String {
    guard meters >= 1000 else {
      return VoltString(m, language: language, max(Int((meters / 50).rounded()) * 50, 50))
    }
    return VoltString(km, language: language, decimal(meters / 1000, language: language))
  }

  private static func decimal(_ value: Double, language: String?) -> String {
    let formatter = NumberFormatter()
    formatter.locale = language.map(Locale.init(identifier:)) ?? .current
    formatter.numberStyle = .decimal
    formatter.maximumFractionDigits = 1
    return formatter.string(from: NSNumber(value: value)) ?? "\(value)"
  }

  /// The voice reads French or, in any other language, the English texts of VoltNav.
  private static var spokenLanguage: String {
    MWMTextToSpeech.currentLanguage()?.code == "fr" ? "fr" : "en"
  }

  // MARK: - Driving alerts

  static func title(_ alert: PhoneAlert) -> String { title(alert, language: nil) }

  /// Nil when there is nothing to add to the title.
  static func detail(_ alert: PhoneAlert) -> String? { detail(alert, language: nil) }

  static func spoken(_ alert: PhoneAlert) -> String {
    let language = spokenLanguage
    return [title(alert, language: language), detail(alert, language: language)].compactMap { $0 }.joined(separator: ". ")
  }

  private static func title(_ alert: PhoneAlert, language: String?) -> String {
    let toStop = alert.station != nil
    let key = switch alert.kind {
    case .batteryCritical: "volt_alert_battery_critical"
    case .batteryLow: "volt_alert_battery_low"
    case .chargeNeeded: toStop ? "volt_alert_stop_out_of_reach" : "volt_alert_charge_needed"
    case .chargeRecommended: toStop ? "volt_alert_stop_tight" : "volt_alert_charge_recommended"
    case .chargeAdvised: toStop ? "volt_alert_stop_tight" : "volt_alert_charge_advised"
    case .telemetryLost: "volt_alert_telemetry_lost"
    case .chargerAhead: "volt_alert_charger_ahead"
    default: "volt_alert_arrived"
    }
    return VoltString(key, language: language)
  }

  private static func detail(_ alert: PhoneAlert, language: String?) -> String? {
    let battery = alert.batteryPercent.map { percent in
      // Below zero, what is missing to get there.
      let value = percent.intValue < 0 ? "−\(-percent.intValue) %" : "\(percent.intValue) %"
      return VoltString(alert.isMeasured ? "volt_alert_measured" : "volt_alert_estimated", language: language, value)
    }
    switch alert.kind {
    case .batteryCritical, .batteryLow, .arrived:
      return battery.map { VoltString("volt_alert_battery_now", language: language, $0) }
    case .telemetryLost:
      return VoltString("volt_alert_telemetry_lost_text", language: language)
    case .chargerAhead:
      guard let station = alert.station, let km = alert.distanceKm else { return alert.station }
      return VoltString("volt_alert_charger_ahead_text", language: language, station,
                        decimal(km.doubleValue, language: language))
    default:
      guard let station = alert.station else {
        return battery.map { VoltString("volt_alert_arrival_soc", language: language, $0) }
      }
      return battery.map { VoltString("volt_alert_stop_soc", language: language, station, $0) }
    }
  }
}
