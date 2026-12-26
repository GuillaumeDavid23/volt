import VoltEvCore

/// The charge proposed while driving when the battery falls short. The rules are in the Kotlin code shared with Android
/// (PhoneEnRoute.kt). Main thread only, as that code.
final class VoltEnRoute {
  private let core: PhoneEnRoute
  /// What became of the stop accepted, not told yet by the car.
  private var noticeForCar: PhoneAddNotice?

  init(core: PhoneEnRoute) {
    self.core = core
    core.words = { VoltTexts.spoken($0) }
    core.onNotice = { [weak self] notice in
      self?.noticeForCar = notice
      Toast.show(withText: VoltTexts.notice(notice))
    }
  }

  var proposal: PhoneChargeProposal? { core.proposal }

  func follow(_ remaining: VoltRemaining, speed: Double) {
    core.follow(remainingKm: remaining.km, remainingS: remaining.seconds,
                completionPercent: remaining.completionPercent, speedMps: speed)
  }

  func add(_ shown: PhoneChargeProposal) { core.add(shown: shown) }

  func goOn() { core.goOn() }

  func takeNoticeForCar() -> PhoneAddNotice? {
    defer { noticeForCar = nil }
    return noticeForCar
  }
}

/// The words of Android (VoltQuestionText.kt, VoltStopAdder.kt).
extension VoltTexts {
  static func title(_ proposal: PhoneChargeProposal) -> String {
    if proposal.isRisk { return VoltString(proposal.isAtStop ? "volt_a6_ask_risk_stop" : "volt_a6_ask_risk", "") }
    return VoltString(proposal.isAtStop ? "volt_a6_ask_comfort_stop" : "volt_a6_ask_comfort", "",
                      Int(proposal.percentWithout))
  }

  static func detail(_ proposal: PhoneChargeProposal) -> String {
    guard let station = proposal.station else { return VoltString("volt_a6_ask_no_station") }
    let charge = VoltString(proposal.isAtStop ? "volt_a6_ask_station_stop" : "volt_a6_ask_station", name(station),
                            VoltString("volt_nav_next_km", Int(proposal.km)), duration(proposal.detourS),
                            duration(proposal.chargeS), Int(proposal.arrivalPercent))
    let doubts = [proposal.isAccessToConfirm ? VoltString("volt_trip_access_to_confirm") : nil,
                  proposal.report.map { report($0) }]
    let backup = proposal.backup.map {
      VoltString("volt_a6_ask_backup", name($0), VoltString("volt_nav_next_km", Int(proposal.backupKm)))
    }
    return [charge, doubts.compactMap { $0 }.joined(separator: " · "), backup].compactMap { $0 }.joined(separator: "\n")
  }

  /// Said once, short: the figure, and where to charge.
  static func spoken(_ proposal: PhoneChargeProposal) -> String {
    let (language, km) = (spokenLanguage, Int(proposal.km))
    if proposal.station == nil { return VoltString("volt_a6_say_risk_none", language: language) }
    if proposal.isRisk { return VoltString("volt_a6_say_risk", language: language, km) }
    if proposal.isAtStop { return VoltString("volt_a6_say_comfort_stop", language: language, km) }
    return VoltString("volt_a6_say_comfort", language: language, Int(proposal.percentWithout), km)
  }

  static func notice(_ notice: PhoneAddNotice) -> String {
    switch notice {
    case .adding: VoltString("volt_a6_stop_adding")
    case .added: VoltString("volt_a6_stop_added")
    case .partlyAdded: VoltString("volt_a6_stop_partly_added")
    default: VoltString("volt_a6_stop_not_added")
    }
  }
}
