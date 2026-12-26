import SwiftUI
import VoltEvCore

/// The level read on the dashboard: a slider, then − and + for the last points.
struct BatteryLevelView: View {
  let garage: VoltVehicles
  /// Where [preset] comes from.
  private let source: String?
  private let done: (Int) -> Void
  @State private var percent: Double

  init(garage: VoltVehicles, preset: Int? = nil, source: String? = nil, done: ((Int) -> Void)? = nil) {
    self.garage = garage
    self.source = source
    self.done = done ?? {
      garage.enterLevel($0)
      VoltScreens.closeSheet()
    }
    _percent = State(initialValue: preset.map(Double.init) ?? garage.level.percent?.doubleValue ?? 50)
  }

  var body: some View {
    VStack(spacing: 20) {
      Text(VoltTexts.percent(Int(percent)))
        .font(.system(size: 52, weight: .bold).monospacedDigit())
        .foregroundColor(.voltText)
        .accessibilityHidden(true)
      HStack(spacing: 16) {
        step("minus", -1, VoltString("volt_battery_picker_minus"))
        Slider(value: $percent, in: 0 ... 100, step: 1).tint(.voltBrand)
          .accessibilityValue(VoltTexts.percent(Int(percent)))
        step("plus", 1, VoltString("volt_battery_picker_plus"))
      }
      VStack(spacing: 6) {
        Text(VoltString("volt_battery_picker_hint"))
        if let last = source ?? last { Text(last) }
      }
      .font(.footnote).foregroundColor(.voltSecondary).multilineTextAlignment(.center)
      VoltMainButton(title: VoltString("volt_battery_picker_ok")) { done(Int(percent)) }
      Spacer(minLength: 0)
    }
    .padding(20)
  }

  private var last: String? {
    guard let known = garage.level.percent else { return nil }
    let line = VoltString("volt_finhome_level_line", known.intValue, VoltTexts.state(garage.level))
    return VoltString("volt_finhome_picker_last", line)
  }

  private func step(_ symbol: String, _ points: Double, _ label: String) -> some View {
    Button { percent = min(max(percent + points, 0), 100) } label: {
      Image(systemName: symbol).font(.title3.weight(.semibold)).frame(width: 48, height: 48)
        .background(Color.voltBackground, in: Circle())
    }
    .foregroundColor(.voltBrand)
    .accessibilityLabel(label)
  }
}

/// The fuel left, or a stop at the pump.
struct FuelLevelView: View {
  let garage: VoltVehicles
  let vehicle: PhoneVehicle
  @State private var left: String
  @State private var added = ""
  @State private var odometer = ""
  @State private var isFull = true
  @State private var error: String?

  init(garage: VoltVehicles, vehicle: PhoneVehicle) {
    self.garage = garage
    self.vehicle = vehicle
    _left = State(initialValue: garage.vehicles.first { $0.id == vehicle.id }?.fuelLeftLiters
      .map { VoltTexts.number($0.value) } ?? "")
  }

  var body: some View {
    VoltList {
      Section {
        field(VoltString("volt_fuel_level"), $left)
        Button(VoltString("volt_form_save"), action: saveLevel)
          .foregroundColor(.voltBrand)
          .disabled(VoltTexts.typedNumber(left) == nil)
      }
      Section(VoltString("volt_fuel_filled")) {
        field(VoltString("volt_fuel_filled_liters"), $added)
        Toggle(VoltString("volt_fuel_filled_full"), isOn: $isFull)
        field(VoltString("volt_fuel_filled_odometer"), $odometer)
        if let error { Text(error).font(.footnote).foregroundColor(Color(UIColor.buttonRed)) }
        Button(VoltString("volt_fuel_filled"), action: saveStop).foregroundColor(.voltBrand)
      }
    }
  }

  private func field(_ title: String, _ text: Binding<String>) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(title).font(.footnote).foregroundColor(.voltSecondary)
      TextField("", text: text).keyboardType(.decimalPad).accessibilityLabel(title)
    }
  }

  private func saveLevel() {
    guard let liters = VoltTexts.typedNumber(left) else { return }
    garage.enterFuel(max(liters, 0), in: vehicle)
    VoltScreens.closeSheet()
  }

  private func saveStop() {
    if garage.filled(vehicle, liters: VoltTexts.typedNumber(added), toFull: isFull,
                     odometerKm: VoltTexts.typedNumber(odometer)) {
      VoltScreens.closeSheet()
    } else {
      error = VoltString("volt_fuel_filled_missing")
    }
  }
}
