import VoltEvCore

/// A question of the guidance, answered without stopping, on the phone or in the car.
struct VoltDriveQuestion {
  struct Choice {
    let title: String
    var isMain = false
    let answer: () -> Void
  }

  enum Kind { case charge, fuel, filled }

  let kind: Kind
  let title: String
  var detail: String?
  /// The car may not arrive: never shown as a mere advice.
  var isRisk = false
  /// The stop proposed.
  var stopId: String?
  let choices: [Choice]
}

/// The charge or the refuel proposed while driving when the battery or the tank falls short. The rules are in the Kotlin
/// code shared with Android (PhoneEnRoute.kt, PhoneEnRouteFuel.kt). Main thread only, as that code.
final class VoltEnRoute {
  private let core: PhoneEnRoute
  private let fuel: PhoneEnRouteFuel
  /// What became of the stop accepted, not told yet by the car.
  private var noticeForCar: PhoneAddNotice?

  init(core: PhoneEnRoute, fuel: PhoneEnRouteFuel) {
    self.core = core
    self.fuel = fuel
    core.words = { VoltTexts.spoken($0) }
    fuel.words = { VoltTexts.spoken($0) }
    core.onNotice = { [weak self] notice in
      self?.noticeForCar = notice
      Toast.show(withText: VoltTexts.notice(notice))
    }
  }

  /// A car has either a battery to charge or a tank to fill: one question at a time.
  var question: VoltDriveQuestion? {
    if let proposal = core.proposal {
      return VoltDriveQuestion(kind: .charge, title: VoltTexts.title(proposal), detail: VoltTexts.detail(proposal),
                               isRisk: proposal.isRisk, stopId: proposal.station?.id,
                               choices: choices(add: proposal.station.map { _ in { [core] in core.add(shown: proposal) } },
                                                goOn: core.goOn))
    }
    if let proposal = fuel.proposal {
      return VoltDriveQuestion(kind: .fuel, title: VoltTexts.title(proposal), detail: VoltTexts.detail(proposal),
                               isRisk: proposal.isRisk, stopId: proposal.stop?.id,
                               choices: choices(add: proposal.stop.map { _ in { [fuel] in fuel.add(shown: proposal) } },
                                                goOn: fuel.goOn))
    }
    guard fuel.asksIfFilled else { return nil }
    return VoltDriveQuestion(kind: .filled, title: VoltString("volt_a6_ask_filled"), choices: [
      .init(title: VoltString("volt_a6_yes"), isMain: true) { [fuel] in fuel.answerFilled(isFull: true) },
      .init(title: VoltString("volt_a6_no")) { [fuel] in fuel.answerFilled(isFull: false) },
    ])
  }

  private func choices(add: (() -> Void)?, goOn: @escaping () -> Void) -> [VoltDriveQuestion.Choice] {
    let goOn = VoltDriveQuestion.Choice(title: VoltString("volt_a6_go_on"), answer: goOn)
    guard let add else { return [goOn] }
    return [.init(title: VoltString("volt_a6_add_stop"), isMain: true, answer: add), goOn]
  }

  func follow(_ remaining: VoltRemaining, speed: Double) {
    core.follow(remainingKm: remaining.km, remainingS: remaining.seconds,
                completionPercent: remaining.completionPercent, speedMps: speed)
    fuel.follow(remainingKm: remaining.km, remainingS: remaining.seconds,
                completionPercent: remaining.completionPercent, speedMps: speed)
  }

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

  static func title(_ proposal: PhoneFuelProposal) -> String {
    VoltString(proposal.isRisk ? "volt_a6_ask_fuel_risk" : "volt_a6_ask_fuel", Int(proposal.rangeKm))
  }

  static func detail(_ proposal: PhoneFuelProposal) -> String {
    guard let stop = proposal.stop else {
      return VoltString(proposal.hasNoList ? "volt_fuel_no_list" : "volt_a6_ask_no_fuel")
    }
    return place(stop) + "\n" + detail(stop)
  }

  static func spoken(_ proposal: PhoneFuelProposal) -> String {
    let language = spokenLanguage
    guard let stop = proposal.stop else {
      return VoltString(proposal.hasNoList ? "volt_a6_say_fuel_risk_no_list" : "volt_a6_say_fuel_risk_none",
                        language: language)
    }
    return VoltString(proposal.isRisk ? "volt_a6_say_fuel_risk" : "volt_a6_say_fuel_comfort", language: language,
                      Int(stop.km))
  }

  static func notice(_ notice: PhoneAddNotice) -> String {
    switch notice {
    case .adding: VoltString("volt_a6_stop_adding")
    case .added: VoltString("volt_a6_stop_added")
    case .partlyAdded: VoltString("volt_a6_stop_partly_added")
    case .returnToCheck: VoltString("volt_a6_return_to_check")
    default: VoltString("volt_a6_stop_not_added")
    }
  }
}
