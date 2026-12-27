import SwiftUI
import VoltEvCore

/// « Arrêt recharge »: how long the charge takes, then what is left of it, and the level confirmed on leaving.
struct ChargeView: View {
  private enum Asked: String, Identifiable {
    /// The level at the plug, then the charge starts.
    case start
    case update
    case leave

    var id: String { rawValue }
  }

  private static let refreshPeriod: TimeInterval = 10

  @ObservedObject var charge: VoltCharge
  @ObservedObject var garage: VoltVehicles
  private let powers: [PhoneChargePower]
  @State private var power: Int
  @State private var target: Double
  @State private var asked: Asked?

  /// [offer]: the charger where the car stands, for its power and what the plan needs there.
  init(garage: VoltVehicles, offer: PhoneChargeOffer?) {
    charge = garage.charge
    self.garage = garage
    let kw = offer?.power?.kw ?? 0
    powers = garage.charge.powers(stationKw: kw)
    _power = State(initialValue: garage.charge.powerIndex(in: powers, stationKw: kw))
    _target = State(initialValue: Double(garage.charge.target(planned: offer?.targetPercent?.intValue ?? 0)))
  }

  var body: some View {
    TimelineView(.periodic(from: .now, by: Self.refreshPeriod)) { _ in
      content(charge.view(powers[power], target: Int(target)))
    }
    .sheet(item: $asked, content: ask)
  }

  private func content(_ view: PhoneChargeView) -> some View {
    VoltList {
      Section {
        summary(view)
        if let warning = VoltTexts.warning(view) { Text(warning).foregroundColor(.voltWarning) }
        ChargeGauge(view: view)
        if view.percent != nil { figures(view) }
        if let basis = VoltTexts.basis(view) {
          Text(basis).font(.footnote).foregroundColor(view.basis == .estimated ? .voltWarning : .voltSecondary)
        }
        if view.isRunning {
          Text(VoltTexts.progress(view)).font(.footnote).foregroundColor(.voltSecondary)
        }
        if view.basis != .measured || view.percent == nil {
          Button(VoltString(view.percent == nil ? "volt_a451_charge_set_level" : "volt_prep_update_level")) { asked = .update }
            .foregroundColor(.voltBrand)
        }
      } header: {
        Text(VoltString(view.isRunning ? "volt_prep_charging" : "volt_a451_charge_idle"))
      }
      Section {
        Picker(VoltString("volt_a451_charge_station_power"), selection: $power) {
          ForEach(powers.indices.filter { !view.isRunning || powers[$0].isFast == powers[power].isFast }, id: \.self) {
            Text(VoltTexts.power(powers[$0])).tag($0)
          }
        }
        .onChange(of: power) { charge.changePower(powers[$0]) }
        VStack(alignment: .leading, spacing: 4) {
          Text("\(VoltString("volt_charge_target_description")) · \(VoltTexts.percent(Int(target)))")
          Slider(value: $target, in: 20 ... 100, step: 5).tint(.voltBrand)
            .accessibilityLabel(VoltString("volt_charge_target_description"))
            .accessibilityValue(VoltTexts.percent(Int(target)))
        }
        .onChange(of: target) { charge.changeTarget(Int($0)) }
      } footer: {
        if let vehicle = garage.activeVehicle { Text(VoltString("volt_a451_charge_vehicle", vehicle.name)) }
      }
      Section {
        if view.isRunning {
          VoltMainButton(title: VoltString("volt_charge_leave")) { asked = .leave }
          Button(VoltString("volt_charge_cancel"), role: .destructive, action: charge.cancel)
        } else if view.isReached {
          VoltMainButton(title: VoltString("volt_a451_charge_leave_now"), action: VoltScreens.closeSheet)
        } else {
          VoltMainButton(title: VoltString("volt_charge_start"), action: start)
        }
      }
    }
  }

  @ViewBuilder
  private func summary(_ view: PhoneChargeView) -> some View {
    if view.leftAtMs == 0, let minutes = view.minutesLeft?.intValue {
      VStack(alignment: .leading, spacing: 2) {
        Text(VoltTexts.timeTitle(view)).font(.subheadline).foregroundColor(.voltSecondary)
        Text(VoltTexts.about(minutes: minutes)).font(.largeTitle.weight(.bold)).foregroundColor(.voltText)
      }
      .accessibilityElement(children: .combine)
    } else if view.leftAtMs == 0, view.isReached {
      VStack(alignment: .leading, spacing: 4) {
        Text(VoltTexts.reachedTitle(view)).font(.title3.weight(.bold)).foregroundColor(.voltText)
        if let note = VoltTexts.reachedNote(view) { Text(note).foregroundColor(.voltSecondary) }
      }
      if let next = view.raiseTo?.doubleValue {
        Button(VoltString("volt_a451_charge_raise", Int(next))) { target = next }.foregroundColor(.voltBrand)
      }
    }
  }

  private func figures(_ view: PhoneChargeView) -> some View {
    HStack(alignment: .top) {
      figure(VoltString("volt_prep_level_now"), VoltTexts.percent(view) ?? "")
      figure(VoltString("volt_prep_target"), VoltTexts.percent(Int(view.targetPercent)))
      if view.departureMs > 0, view.leftAtMs == 0 {
        figure(VoltString("volt_a451_charge_leave_at"), VoltTexts.clock(ms: view.departureMs))
      }
    }
  }

  private func figure(_ title: String, _ value: String) -> some View {
    VStack(alignment: .leading, spacing: 2) {
      Text(title).font(.caption).foregroundColor(.voltSecondary)
      Text(value).font(.headline.monospacedDigit()).foregroundColor(.voltText)
    }
    .frame(maxWidth: .infinity, alignment: .leading)
    .accessibilityElement(children: .combine)
  }

  // MARK: - Actions

  private func start() {
    if !charge.start(powers[power], target: Int(target)) { asked = .start }
  }

  private func ask(_ reason: Asked) -> some View {
    let leaving = reason == .leave ? charge.leaveLevel : nil
    let shown = reason == .update ? charge.view(powers[power], target: Int(target)).percent?.intValue : nil
    return VStack(alignment: .leading, spacing: 8) {
      Text(VoltString("volt_vehicle_battery")).font(.headline).foregroundColor(.voltText).padding([.top, .horizontal], 20)
      BatteryLevelView(garage: garage, preset: leaving.map { Int($0.percent) } ?? shown,
                       source: leaving.map(VoltTexts.source)) { answer(reason, $0) }
    }
    .background(Color.voltSurface.ignoresSafeArea())
  }

  private func answer(_ reason: Asked, _ percent: Int) {
    asked = nil
    guard reason == .leave else {
      garage.enterLevel(percent)
      if reason == .start { _ = charge.start(powers[power], target: Int(target)) }
      return
    }
    let (chosen, wanted) = (powers[power], Int(target))
    let wasOpen = charge.leave(percent) { replan in
      guard let replan else { return }
      VoltScreens.tell(replan) { _ = garage.charge.start(chosen, target: wanted) }
    }
    Toast.show(withText: VoltString(wasOpen ? "volt_charge_done" : "volt_charge_done_late", percent))
    VoltScreens.closeSheet()
  }
}

/// The battery with its target. An estimate is paler than a level read on the car or typed.
private struct ChargeGauge: View {
  let view: PhoneChargeView

  var body: some View {
    GeometryReader { space in
      ZStack(alignment: .leading) {
        Capsule().fill(Color.voltBackground)
        Capsule().fill(Color.voltBrand.opacity(view.basis == .estimated ? 0.55 : 1))
          .frame(width: space.size.width * share(view.percent?.doubleValue ?? 0))
        Rectangle().fill(Color.voltText).frame(width: 3)
          .offset(x: (space.size.width - 3) * share(Double(view.targetPercent)))
      }
    }
    .frame(height: 22)
    .accessibilityElement()
    .accessibilityLabel(VoltTexts.gauge(view))
  }

  private func share(_ percent: Double) -> Double { min(max(percent / 100, 0), 1) }
}
