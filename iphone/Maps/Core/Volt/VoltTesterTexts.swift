import VoltEvCore

/// The words of Android for the profile, the tester programme and the reports.
extension VoltTexts {
  static func moment(_ timeMs: Int64) -> String {
    DateFormatter.localizedString(from: Date(timeIntervalSince1970: Double(timeMs) / 1000), dateStyle: .medium,
                                  timeStyle: .short)
  }

  static func title(_ news: PhoneTesterNews) -> String {
    switch news {
    case .suspended: VoltString("volt_suspended_title")
    case .appealAnswered: VoltString("volt_suspended_answered")
    case .testerEnded: VoltString("volt_access_ended_tester")
    default: VoltString("volt_access_ended_profile")
    }
  }

  // MARK: - Settings

  static func profileRow(_ testers: PhoneTesters) -> String {
    if testers.hasEnded, testers.withdrawals.isEmpty, !testers.wasTester { return title(.profileEnded) }
    guard testers.isNamed, let name = testers.username else { return VoltString("volt_profile_entry") }
    return VoltString("volt_profile_entry_named", name)
  }

  static func testersRow(_ testers: PhoneTesters) -> String {
    if testers.hasEnded, testers.withdrawals.isEmpty, testers.wasTester { return title(.testerEnded) }
    return VoltString(testers.isTester ? "volt_ios_testers_entry" : "volt_testers_entry_join")
  }

  // MARK: - Refusals

  /// Why the invitation was not accepted.
  static func joining(_ error: String?) -> String {
    switch error {
    case PhoneTesterAnswer.companion.UNREACHABLE: VoltString("volt_testers_error_network")
    case "expired": VoltString("volt_testers_error_expired")
    case "used_up", "revoked": VoltString("volt_testers_error_used")
    case "too_many_devices": VoltString("volt_testers_error_devices")
    case "too_many": VoltString("volt_testers_error_many")
    case "age_required": VoltString("volt_testers_error_age")
    case "suspended": VoltString("volt_suspended_title")
    case "bad_email": VoltString("volt_testers_error_email")
    default: VoltString("volt_testers_error_code")
    }
  }

  /// Why the profile was not made, changed or found.
  static func profile(_ error: String?) -> String {
    switch error {
    case PhoneTesterAnswer.companion.UNREACHABLE: VoltString("volt_testers_error_network")
    case "bad_email": VoltString("volt_testers_error_email")
    case "age_required": VoltString("volt_profile_error_age")
    case "too_many": VoltString("volt_testers_error_many")
    case "unknown_code": VoltString("volt_profile_recover_unknown")
    case "no_access": VoltString("volt_profile_ended")
    default: VoltString("volt_testers_refused")
    }
  }

  /// Why something asked with the access of this phone was not done.
  static func failure(_ answer: PhoneTesterAnswer, _ testers: PhoneTesters) -> String {
    if testers.hasEnded { return title(testers.wasTester ? .testerEnded : .profileEnded) }
    switch answer.error {
    case PhoneTesterAnswer.companion.UNREACHABLE: return VoltString("volt_testers_failed")
    case "too_many": return VoltString("volt_testers_error_many")
    default: return VoltString("volt_testers_refused")
    }
  }

  /// Nil when [error] is not about the user name.
  static func username(_ error: String?, isInvited: Bool) -> String? {
    switch error {
    case "taken": VoltString(isInvited ? "volt_testers_name_taken" : "volt_profile_name_taken")
    case "reserved": VoltString("volt_profile_name_reserved")
    case "bad_username": VoltString("volt_profile_name_bad")
    case "username_required": VoltString("volt_testers_name_help")
    default: nil
    }
  }

  // MARK: - Suspension

  static func why(_ suspension: EvSuspension) -> String {
    let reason = switch suspension.reason {
    case "fraud": "volt_suspended_fraud"
    case "api_abuse": "volt_suspended_api"
    case "attack": "volt_suspended_attack"
    default: "volt_suspended_terms"
    }
    let since = DateFormatter.localizedString(from: Date(timeIntervalSince1970: Double(suspension.sinceMs) / 1000),
                                              dateStyle: .long, timeStyle: .none)
    return VoltString("volt_suspended_why", since, VoltString(reason), suspension.message)
  }

  static func appeal(_ suspension: EvSuspension) -> String? {
    suspension.appeal.map {
      VoltString("volt_suspended_appeal", $0, suspension.answer ?? VoltString("volt_suspended_waiting"))
    }
  }

  // MARK: - Reports

  static func title(_ category: EvReportCategory) -> String {
    switch category {
    case .route: VoltString("volt_testers_cat_route")
    case .exit: VoltString("volt_testers_cat_exit")
    case .blockedRoad: VoltString("volt_testers_cat_blocked_road")
    case .destination: VoltString("volt_testers_cat_destination")
    case .charging: VoltString("volt_testers_cat_charging")
    case .range: VoltString("volt_testers_cat_range")
    case .voice: VoltString("volt_testers_cat_voice")
    case .display: VoltString("volt_testers_cat_display")
    case .suggestion: VoltString("volt_testers_cat_suggestion")
    default: VoltString("volt_testers_cat_other")
    }
  }

  static func title(_ report: PhoneSentReport) -> String {
    let state = switch report.status {
    case "confirmed": "volt_testers_state_confirmed"
    case "in_progress": "volt_testers_state_in_progress"
    case "fixed": "volt_testers_state_fixed"
    case "closed": "volt_testers_state_closed"
    default: "volt_testers_state_new"
    }
    return "\(title(report.category)) · \(VoltString(state))"
  }

  static func answer(_ report: PhoneSentReport) -> String? {
    lines([report.answer, report.fixedIn.map { VoltString("volt_testers_fixed_in", $0.intValue) }])
  }

  /// One line for each value, as it will be sent.
  static func preview(_ moment: PhoneMoment, withContext: Bool, withPlace: Bool) -> String {
    let labels = [
      "app": "volt_testers_ctx_app", "ios": "volt_ios_ctx_system", "phone": "volt_testers_ctx_phone",
      "navigating": "volt_testers_ctx_navigating", "remaining_km": "volt_testers_ctx_remaining_km",
      "recalculations": "volt_testers_ctx_recalculations", "stops_ahead": "volt_testers_ctx_stops_ahead",
      "battery_pct": "volt_testers_ctx_battery_pct",
      "battery_source": "volt_testers_ctx_battery_source", "vehicle": "volt_testers_ctx_vehicle",
      "car_play": "volt_ios_ctx_car_play", "lat": "volt_testers_ctx_lat", "lon": "volt_testers_ctx_lon",
      "destination_lat": "volt_testers_ctx_destination_lat", "destination_lon": "volt_testers_ctx_destination_lon",
    ]
    let time = "\(VoltString("volt_testers_ctx_time")) : \(self.moment(moment.timeMs))"
    let fields = moment.fields(withContext: withContext, withPlace: withPlace).map { field in
      let value = field.flag.map { VoltString($0.boolValue ? "volt_testers_yes" : "volt_testers_no") } ?? field.text
      return "\(labels[field.name].map { VoltString($0) } ?? field.name) : \(value)"
    }
    return ([time] + fields).joined(separator: "\n")
  }
}
