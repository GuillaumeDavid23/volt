import Combine
import VoltEvCore

/// The charge followed from the plug to the departure, and the questions on the level after a stop. The rules are in the
/// Kotlin code shared with Android (PhoneCharge.kt). Main thread only, as that code.
final class VoltCharge: ObservableObject {
  @Published private(set) var isRunning: Bool
  /// Waits for the car to stand still.
  @Published private(set) var question: PhoneLevelQuestion?
  /// The charger of the route where the car stands.
  @Published private(set) var offer: PhoneChargeOffer?

  private let core: PhoneCharge

  init(core: PhoneCharge) {
    self.core = core
    isRunning = core.isRunning
    core.onChange = { [weak self] in self?.refresh() }
  }

  func refresh() {
    if isRunning != core.isRunning { isRunning = core.isRunning }
    let now = core.question
    if now?.percent != question?.percent || now?.isAfterCharge != question?.isAfterCharge { question = now }
    let here = core.offer
    if here?.name != offer?.name { offer = here }
  }

  var canCharge: Bool { core.canCharge }

  // MARK: - Screen

  func powers(stationKw: Double) -> [PhoneChargePower] { core.powers(stationKw: stationKw) }

  func powerIndex(in powers: [PhoneChargePower], stationKw: Double) -> Int {
    Int(core.powerIndex(powers: powers, stationKw: stationKw))
  }

  func target(planned: Int) -> Int { Int(core.target(planned: Int32(planned))) }

  func view(_ power: PhoneChargePower, target: Int) -> PhoneChargeView {
    core.view(power: power, target: Int32(target))
  }

  var leaveLevel: PhoneLeaveLevel? { core.leaveLevel() }

  /// False when the level at the plug has to be asked first.
  func start(_ power: PhoneChargePower, target: Int) -> Bool { core.start(power: power, target: Int32(target)) }

  func changePower(_ power: PhoneChargePower) { core.changePower(power: power) }

  func changeTarget(_ percent: Int) { core.changeTarget(percent: Int32(percent)) }

  /// [done] is given what the rest of the guidance becomes. False when the car had already left.
  func leave(_ percent: Int, done: @escaping (PhoneReplan?) -> Void) -> Bool {
    core.leave(percent: Int32(percent), done: done)
  }

  func cancel() { core.cancel() }

  // MARK: - Question

  func yes(_ question: PhoneLevelQuestion) { core.yes(question: question) }

  func no(_ question: PhoneLevelQuestion) { core.no(question: question) }
}

/// The words of Android for a charge (VoltChargeActivity.kt, VoltChargeReplan.kt, VoltQuestionTexts.kt).
extension VoltTexts {
  static func power(_ power: PhoneChargePower) -> String {
    VoltString(power.isFast ? "volt_charge_power_dc" : "volt_charge_power_ac", number(power.kw))
  }

  static func clock(ms: Int64) -> String {
    clock(after: 0, now: Date(timeIntervalSince1970: Double(ms) / 1000))
  }

  /// « 1 h 05 »
  static func about(minutes: Int) -> String {
    minutes < 60 ? VoltString("volt_prep_time_min", minutes) : VoltString("volt_prep_time_hours", minutes / 60, minutes % 60)
  }

  static func percent(_ view: PhoneChargeView) -> String? {
    view.percent.map { view.basis == .estimated ? VoltString("volt_charge_soc", $0.intValue) : percent($0.intValue) }
  }

  /// Where the level comes from; nil without one.
  static func basis(_ view: PhoneChargeView) -> String? {
    guard view.percent != nil else { return nil }
    switch view.basis {
    case .measured: return VoltString("volt_prep_basis_measured")
    case .typed: return VoltString("volt_a451_charge_basis_typed", clock(ms: view.levelAtMs))
    default:
      return view.points > 0 ? VoltString("volt_a451_charge_basis_estimated", Int(view.points)) :
        VoltString("volt_a451_charge_basis_estimated_plain")
    }
  }

  static func gauge(_ view: PhoneChargeView) -> String {
    let target = Int(view.targetPercent)
    guard let percent = view.percent?.intValue else { return VoltString("volt_a451_charge_gauge_unknown", target) }
    let how = switch view.basis {
    case .measured: "volt_a451_charge_gauge_measured"
    case .typed: "volt_a451_charge_gauge_typed"
    default: "volt_a451_charge_gauge_estimated"
    }
    return VoltString("volt_a451_charge_gauge", percent, VoltString(how), target)
  }

  /// Above the time: a charge to come, or what is left of the one under way.
  static func timeTitle(_ view: PhoneChargeView) -> String {
    guard view.isRunning else { return VoltString("volt_a451_charge_preview_label") }
    return VoltString(view.basis == .estimated ? "volt_prep_time_left_estimate" : "volt_prep_time_left")
  }

  static func reachedTitle(_ view: PhoneChargeView) -> String {
    guard view.isRunning else { return VoltString("volt_a451_charge_reached_title") }
    return VoltString(view.basis == .measured ? "volt_prep_reached_measured" : "volt_prep_reached_estimate")
  }

  static func reachedNote(_ view: PhoneChargeView) -> String? {
    if view.isRunning { return view.basis == .measured ? nil : VoltString("volt_a451_charge_reached_check") }
    return VoltString(view.raiseTo == nil ? "volt_a451_charge_reached_full" : "volt_a451_charge_reached_body")
  }

  /// What the driver has to know first: the car has left, or may have, or its level is missing.
  static func warning(_ view: PhoneChargeView) -> String? {
    if view.leftAtMs > 0 { return VoltString("volt_charge_left_line", clock(ms: view.leftAtMs)) }
    if view.mayHaveLeft { return VoltString("volt_charge_maybe_left") }
    return view.percent == nil ? VoltString("volt_charge_level_needed") : nil
  }

  static func progress(_ view: PhoneChargeView) -> String {
    VoltString("volt_a451_charge_detail", number(view.powerKw), number(view.deliveredKwh), Int(view.elapsedMin))
  }

  static func source(_ level: PhoneLeaveLevel) -> String {
    if let highest = level.highest?.intValue {
      return VoltString("volt_charge_resumed_line", Int(level.percent), highest)
    }
    return VoltString("volt_charge_estimate_line", Int(level.percent), Int(level.points))
  }

  static func offer(_ offer: PhoneChargeOffer) -> String {
    VoltString("volt_charge_offer", offer.name.isEmpty ? VoltString("volt_charger_generic_name") : offer.name)
  }

  static func question(_ question: PhoneLevelQuestion) -> String {
    question.isAfterCharge ? VoltString("volt_a6_ask_after_charge") : VoltString("volt_a6_ask_level", Int(question.percent))
  }

  static func rest(_ replan: PhoneReplan) -> String {
    let (percent, arrival) = (Int(replan.percent), Int(replan.arrivalPercent))
    let names = replan.stations.map(name).joined(separator: ", ")
    let text = switch replan.kind {
    case .direct: VoltString("volt_replan_direct", percent, arrival)
    case .next: VoltString("volt_replan_next", percent, names, Int(replan.nextArrivalPercent),
                           Int(replan.nextDeparturePercent), arrival)
    case .fewerStops: VoltString("volt_replan_fewer", percent, names, arrival)
    case .theNewStops: VoltString("volt_replan_new", percent, names, arrival)
    default: VoltString("volt_replan_infeasible", percent)
    }
    let reserve = Int(replan.underReservePercent)
    return [text, reserve > 0 ? VoltString("volt_topup_title_below", arrival, reserve) : nil,
            replan.isForWayBack ? VoltString("volt_replan_way_back_kept") : nil,
            replan.isShortForWayBack ? VoltString("volt_replan_way_back_short") : nil]
      .compactMap { $0 }.joined(separator: "\n\n")
  }
}
