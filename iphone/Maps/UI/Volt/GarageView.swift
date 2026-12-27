import SwiftUI
import VoltEvCore

/// « Mes véhicules »: the active one with its energy, the others, and how to add one.
struct GarageView: View {
  @ObservedObject var garage: VoltVehicles
  @State private var deleted: PhoneVehicle?

  var body: some View {
    VoltList {
      Section {
        if garage.vehicles.isEmpty {
          Text(VoltString("volt_garage_empty")).foregroundColor(.voltSecondary)
        }
        ForEach(garage.vehicles, id: \.id) { vehicle in
          row(vehicle)
            .swipeActions {
              Button(VoltString("volt_garage_delete"), role: .destructive) { deleted = vehicle }
            }
        }
        Button(action: VoltScreens.openPicker) {
          Label(VoltString("volt_garage_add"), systemImage: "plus")
        }
        .foregroundColor(.voltBrand)
        .accessibilityIdentifier("addVehicle")
      } footer: {
        Text(VoltString("volt_garage_intro"))
      }
      Section {
        Button(action: VoltScreens.openTripNotes) {
          VStack(alignment: .leading, spacing: 2) {
            Text(VoltString("volt_feedback_settings_title")).foregroundColor(.voltText)
            Text(VoltString("volt_feedback_settings_summary")).font(.footnote).foregroundColor(.voltSecondary)
          }
        }
      }
    }
    .alert(VoltString("volt_garage_delete_confirm", deleted?.name ?? ""), isPresented: .constant(deleted != nil)) {
      Button(VoltString("volt_garage_delete"), role: .destructive) {
        if let deleted { garage.remove(deleted) }
        deleted = nil
      }
      Button(L("cancel"), role: .cancel) { deleted = nil }
    }
  }

  private func row(_ vehicle: PhoneVehicle) -> some View {
    VStack(alignment: .leading, spacing: 10) {
      HStack(alignment: .firstTextBaseline) {
        Text(vehicle.name).font(.headline).foregroundColor(.voltText)
        Spacer()
        if vehicle.active {
          Label(VoltString("volt_garage_active"), systemImage: "checkmark.circle.fill")
            .font(.footnote.weight(.semibold)).foregroundColor(.voltBrand)
        }
      }
      Text(VoltTexts.describe(vehicle)).font(.subheadline).foregroundColor(.voltSecondary)
      if vehicle.active { EnergyLeftView(level: garage.level, vehicle: vehicle) }
      HStack(spacing: 20) {
        if !vehicle.active {
          Button(VoltString("volt_garage_use")) { VoltScreens.select(vehicle) }
        }
        Button(VoltString("volt_garage_edit")) { VoltScreens.openForm(vehicle) }
        if vehicle.active, garage.charge.canCharge {
          Button(VoltString("volt_charge_title"), action: VoltScreens.openCharge)
        }
      }
      .font(.subheadline.weight(.semibold))
      .foregroundColor(.voltBrand)
      // Without a style of their own, a tap on the row would press every button of it.
      .buttonStyle(.borderless)
    }
    .padding(.vertical, 6)
  }
}

/// The energy left in the active car, where it comes from, and a tap to type it.
private struct EnergyLeftView: View {
  let level: PhoneLevel
  let vehicle: PhoneVehicle

  var body: some View {
    VStack(spacing: 6) {
      line(VoltTexts.left(level, in: vehicle), VoltTexts.detail(level, in: vehicle),
           share: vehicle.powertrain.hasBattery ? level.percent : level.fuelPercent, action: VoltScreens.openLevel)
      if vehicle.powertrain == .plugInHybrid {
        line(level.fuelLiters.map(VoltTexts.liters) ?? VoltString("volt_home_level_enter"),
             VoltString("volt_fuel_tank_left"), share: level.fuelPercent) { VoltScreens.openFuel(vehicle) }
      }
    }
  }

  private func line(_ value: String, _ detail: String, share: NSNumber?, action: @escaping () -> Void) -> some View {
    Button(action: action) {
      VStack(alignment: .leading, spacing: 6) {
        HStack {
          Text(value).font(.title3.weight(.bold)).foregroundColor(.voltText)
          Text(detail).font(.footnote).foregroundColor(.voltSecondary).multilineTextAlignment(.leading)
          Spacer()
          Image(systemName: "pencil").foregroundColor(.voltBrand)
        }
        if let share { ProgressView(value: share.doubleValue, total: 100).tint(.voltBrand) }
      }
      .padding(12)
      .background(Color.voltBackground, in: RoundedRectangle(cornerRadius: 12))
    }
    .buttonStyle(.borderless)
  }
}
