import SwiftUI
import VoltEvCore

/// The name and the figures of a car: a new one typed by hand, or one of the garage. What the driver types becomes
/// theirs, the other figures keep their source.
struct VehicleFormView: View {
  let garage: VoltVehicles
  /// Nil for a new car.
  let vehicle: PhoneVehicle?

  @State private var name: String
  @State private var powertrain: EvPowertrain
  @State private var fuel: EvFuelType
  @State private var heater: EvHeaterKind
  @State private var hybrid: EvHybridKind
  @State private var texts: [PhoneField: String]
  @State private var errors: [PhoneField: String] = [:]
  @State private var isForgetting = false
  @State private var isDeleting = false
  @State private var hasForgotten = false

  private static let powertrains: [EvPowertrain] = [.electric, .petrol, .diesel, .hybrid, .plugInHybrid]
  private static let petrols: [EvFuelType] = [.sp95E10, .sp95, .sp98, .e85, .lpg]
  private static let heaters: [EvHeaterKind] = [.unknown, .heatPump, .resistive]
  private static let hybrids: [EvHybridKind] = [.unknown, .full, .mild]

  init(garage: VoltVehicles, vehicle: PhoneVehicle?) {
    self.garage = garage
    self.vehicle = vehicle
    _name = State(initialValue: vehicle?.name ?? "")
    _powertrain = State(initialValue: vehicle?.powertrain ?? .electric)
    _fuel = State(initialValue: vehicle?.fuel ?? .sp95E10)
    _heater = State(initialValue: vehicle?.heater ?? .unknown)
    _hybrid = State(initialValue: vehicle?.hybrid ?? .unknown)
    _texts = State(initialValue: Self.shown(vehicle))
  }

  /// The figures as the form first shows them: one left as it was is not the driver's.
  private static func shown(_ vehicle: PhoneVehicle?) -> [PhoneField: String] {
    var shown: [PhoneField: String] = [:]
    for field in PhoneField.entries {
      shown[field] = vehicle?.figure(field: field).map { VoltTexts.number($0.value) }
    }
    return shown
  }

  var body: some View {
    VoltList {
      Section {
        TextField(VoltString(vehicle == nil ? "volt_garage_name_hint" : "volt_garage_edit_name"), text: $name)
          .accessibilityIdentifier("vehicleName")
        if vehicle == nil {
          Picker(VoltString("volt_garage_energy"), selection: $powertrain) {
            ForEach(Self.powertrains, id: \.self) { Text(VoltTexts.kind($0)) }
          }
        }
        if choosesFuel {
          Picker(VoltString("volt_fuel_type_title"), selection: $fuel) {
            ForEach(Self.petrols, id: \.self) { Text(VoltTexts.fuel($0)) }
          }
        }
        if vehicle?.powertrain == .hybrid {
          Picker(VoltString("volt_fuel_hybrid_title"), selection: $hybrid) {
            ForEach(Self.hybrids, id: \.self) { Text(VoltTexts.hybrid($0)) }
          }
        }
        if let vehicle, vehicle.powertrain.hasBattery {
          Picker(VoltString("volt_garage_heater_title"), selection: $heater) {
            ForEach(Self.heaters, id: \.self) { Text(VoltTexts.heater($0)) }
          }
        }
      }
      Section {
        ForEach(fields, id: \.self, content: figure)
      } footer: {
        if vehicle == nil {
          Text(VoltString(powertrain.burnsFuel ? "volt_garage_manual_fuel_note" : "volt_garage_manual_note"))
        }
      }
      Section { VoltMainButton(title: VoltString("volt_form_save"), action: save) }
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets())
      if let vehicle { existing(vehicle) }
    }
  }

  @ViewBuilder private func existing(_ vehicle: PhoneVehicle) -> some View {
    if vehicle.powertrain.hasBattery {
      Section(VoltString("volt_garage_learning_title")) {
        Text(hasForgotten ? VoltString("volt_garage_learning_none") : VoltTexts.learning(vehicle))
          .foregroundColor(.voltSecondary)
        if vehicle.learnedTrips > 0, !hasForgotten {
          Button(VoltString("volt_garage_learning_reset")) { isForgetting = true }
            .alert(VoltString("volt_garage_learning_reset_confirm", vehicle.name), isPresented: $isForgetting) {
              Button(VoltString("volt_garage_learning_reset"), role: .destructive) {
                garage.forgetLearning(vehicle)
                hasForgotten = true
              }
              Button(L("cancel"), role: .cancel) {}
            }
        }
      }
    }
    if vehicle.powertrain.burnsFuel {
      Section {
        Button(VoltString("volt_fuel_level")) { VoltScreens.openFuel(vehicle) }.foregroundColor(.voltBrand)
      }
    }
    Section {
      Button(VoltString("volt_garage_delete"), role: .destructive) { isDeleting = true }
        .alert(VoltString("volt_garage_delete_confirm", vehicle.name), isPresented: $isDeleting) {
          Button(VoltString("volt_garage_delete"), role: .destructive) {
            garage.remove(vehicle)
            VoltScreens.leaveForm()
          }
          Button(L("cancel"), role: .cancel) {}
        }
    }
  }

  private var choosesFuel: Bool {
    guard powertrain.burnsFuel, powertrain != .diesel else { return false }
    return vehicle.map { car in Self.petrols.contains { $0 == car.fuel } } ?? true
  }

  private var fields: [PhoneField] {
    var fields: [PhoneField] = []
    if powertrain.hasBattery { fields.append(.usableKwh) }
    if vehicle == nil {
      if powertrain == .electric { fields += [.kwhPer100km, .dcKw] }
    } else if powertrain.hasBattery {
      fields += [.kwhPer100km, .dcKw, .acKw, .healthPercent]
    }
    if powertrain.burnsFuel { fields += [.litersPer100km, .tankLiters] }
    return fields
  }

  private func figure(_ field: PhoneField) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(title(field)).font(.footnote).foregroundColor(.voltSecondary)
      TextField("", text: Binding(get: { texts[field] ?? "" }, set: {
        texts[field] = $0
        errors[field] = nil
      }))
      .keyboardType(.decimalPad)
      .accessibilityLabel(title(field))
      if let error = errors[field] { Text(error).font(.footnote).foregroundColor(Color(UIColor.buttonRed)) }
    }
  }

  private func title(_ field: PhoneField) -> String {
    guard let vehicle else { return newTitle(field) }
    let title: String = switch field {
    case .usableKwh: VoltString("volt_garage_edit_battery")
    case .kwhPer100km: VoltString("volt_garage_edit_ev_consumption")
    case .dcKw: VoltString("volt_garage_edit_dc")
    case .acKw: VoltString("volt_garage_edit_ac")
    case .healthPercent: VoltString("volt_a6_garage_health")
    case .litersPer100km: VoltString("volt_garage_edit_fuel_consumption")
    default: VoltString("volt_fuel_tank")
    }
    return "\(title), \(VoltTexts.origin(vehicle.figure(field: field)?.origin))"
  }

  private func newTitle(_ field: PhoneField) -> String {
    let isPlugIn = powertrain == .plugInHybrid
    return switch field {
    case .usableKwh: VoltString(isPlugIn ? "volt_garage_battery_plugin_hint" : "volt_garage_battery_hint")
    case .kwhPer100km: VoltString("volt_garage_consumption_kwh_hint")
    case .litersPer100km:
      VoltString(isPlugIn ? "volt_garage_consumption_plugin_hint" : "volt_garage_consumption_fuel_hint")
    case .tankLiters: VoltString("volt_garage_tank_hint")
    default: VoltString("volt_garage_dc_hint")
    }
  }

  private func save() {
    let shown = Self.shown(vehicle)
    let figures = PhoneFigures()
    var wrong: Set<PhoneField> = []
    for field in fields {
      let text = texts[field] ?? ""
      guard text != shown[field] ?? "", !text.isEmpty else { continue }
      if let value = VoltTexts.typedNumber(text) {
        figures.set(field: field, value: value)
      } else {
        wrong.insert(field)
      }
    }
    wrong.formUnion(figures.mistyped())
    for field in wrong {
      errors[field] = VoltString("volt_garage_implausible", VoltTexts.number(field.least), VoltTexts.number(field.most))
    }
    if vehicle == nil, powertrain == .electric, (texts[.usableKwh] ?? "").isEmpty {
      errors[.usableKwh] = VoltString("volt_garage_battery_required")
    }
    guard fields.allSatisfy({ errors[$0] == nil }) else { return }
    let label = name.trimmingCharacters(in: .whitespacesAndNewlines)
    if let vehicle {
      garage.edit(vehicle, name: label, heater: vehicle.powertrain.hasBattery ? heater : vehicle.heater,
                  fuel: choosesFuel ? fuel : nil, hybrid: vehicle.powertrain == .hybrid ? hybrid : nil, typed: figures)
    } else {
      garage.add(name: label.isEmpty ? VoltString("volt_garage_default_name") : label, powertrain: powertrain,
                 fuel: choosesFuel ? fuel : .diesel, figures: figures)
    }
    VoltScreens.leaveForm()
  }
}
