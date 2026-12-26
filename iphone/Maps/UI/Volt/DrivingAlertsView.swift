import SwiftUI

/// The settings of the driving alerts, the speed assistant and the traffic: volt_prefs_alerts.xml of Android.
struct DrivingAlertsView: View {
  let garage: VoltVehicles

  @AppStorage(VoltDriving.Setting.alerts.rawValue) private var alerts = false
  @AppStorage(VoltDriving.Setting.battery.rawValue) private var battery = true
  @AppStorage(VoltDriving.Setting.charge.rawValue) private var charge = true
  @AppStorage(VoltDriving.Setting.reserve.rawValue) private var reserve = 15
  @AppStorage(VoltDriving.Setting.chargerAhead.rawValue) private var chargerAhead = true
  @AppStorage(VoltDriving.Setting.batteryLost.rawValue) private var batteryLost = true
  @AppStorage(VoltDriving.Setting.arrival.rawValue) private var arrival = true
  @AppStorage(VoltDriving.Setting.voice.rawValue) private var voice = false
  @AppStorage(VoltDriving.Setting.zones.rawValue) private var zones = true
  @AppStorage(VoltDriving.Setting.zoneVoice.rawValue) private var zoneVoice = true
  @AppStorage(VoltDriving.Setting.overspeedVoice.rawValue) private var overspeedVoice = false
  @AppStorage(VoltDriving.Setting.tolerance.rawValue) private var tolerance = 3
  @State private var traffic: Bool
  @State private var isRefused = false

  init(garage: VoltVehicles) {
    self.garage = garage
    _traffic = State(initialValue: garage.traffic.isOn)
  }

  var body: some View {
    VoltList {
      alertSections
      assistSection
      trafficSection
    }
    // iOS shows none of them until the driver allows them there.
    .alert(VoltString("volt_ios_notifications_off"), isPresented: $isRefused) {
      Button(L("settings")) {
        URL(string: UIApplication.openSettingsURLString).map { UIApplication.shared.open($0) }
      }
      Button(L("cancel"), role: .cancel) {}
    }
    .accessibilityIdentifier("drivingAlerts")
  }

  @ViewBuilder private var alertSections: some View {
    Section(footer: Text(VoltString("volt_alerts_intro"))) {
      toggle("volt_alerts_enabled", "volt_alerts_enabled_summary", changed($alerts) { isOn in
        if isOn { garage.driving.askToNotify { isRefused = !$0 } }
      })
    }
    Section(header: Text(VoltString("volt_alerts_kinds"))) {
      toggle("volt_alerts_battery", nil, changed($battery))
      toggle("volt_alerts_charge_needed", "volt_alerts_charge_needed_summary", changed($charge))
      Picker(VoltString("volt_alerts_reserve"), selection: changed($reserve)) {
        ForEach([10, 15, 20, 25, 30], id: \.self) { Text(VoltTexts.percent($0)).tag($0) }
      }
      .disabled(!charge)
      toggle("volt_alerts_charger_ahead", nil, changed($chargerAhead))
      toggle("volt_alerts_telemetry", nil, changed($batteryLost))
      toggle("volt_alerts_arrival", nil, changed($arrival))
      toggle("volt_alerts_voice", "volt_alerts_voice_summary", changed($voice))
    }
    .disabled(!alerts)
  }

  private var assistSection: some View {
    Section(header: Text(VoltString("volt_assist_category")), footer: Text(VoltString("volt_assist_intro"))) {
      toggle("volt_assist_zones", "volt_assist_zones_summary", changed($zones))
      toggle("volt_assist_zone_voice", nil, changed($zoneVoice)).disabled(!zones)
      toggle("volt_assist_overspeed_voice", "volt_assist_overspeed_voice_summary", changed($overspeedVoice))
      Picker(VoltString("volt_assist_tolerance"), selection: changed($tolerance)) {
        ForEach([0, 3, 5, 10], id: \.self) { Text("\($0) km/h").tag($0) }
      }
      .disabled(!overspeedVoice)
    }
  }

  private var trafficSection: some View {
    Section(header: Text(VoltString("volt_traffic_category")), footer: Text(VoltString("volt_traffic_intro"))) {
      toggle("volt_traffic_enabled", "volt_traffic_enabled_summary", Binding(get: { traffic }, set: { isOn in
        traffic = isOn
        garage.traffic.isOn = isOn
      }))
    }
  }

  private func toggle(_ title: String, _ summary: String?, _ value: Binding<Bool>) -> some View {
    Toggle(isOn: value) {
      VStack(alignment: .leading, spacing: 2) {
        Text(VoltString(title))
        if let summary { Text(VoltString(summary)).font(.footnote).foregroundColor(.voltSecondary) }
      }
    }
  }

  /// Followed at once by the guidance.
  private func changed<Value>(_ value: Binding<Value>, then act: @escaping (Value) -> Void = { _ in }) -> Binding<Value> {
    Binding(get: { value.wrappedValue }, set: { new in
      value.wrappedValue = new
      garage.driving.settingsChanged()
      act(new)
    })
  }
}
