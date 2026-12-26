import SwiftUI
import VoltEvCore

/// The fuel stops advised on the route: the driver may choose others, and adds them or not.
struct TripFuelView: View {
  @ObservedObject var refuel: VoltRefuel
  let close: () -> Void
  @State private var replaced: Replaced?
  @State private var isChoosingPrefs = false

  private struct Replaced: Identifiable {
    let index: Int
    let stop: PhoneRefuelStop
    var id: String { stop.id }
  }

  var body: some View {
    VoltList {
      if let plan = refuel.plan {
        ForEach(Array(plan.stops.enumerated()), id: \.element.id) { index, stop in
          Section {
            RefuelStopRow(stop: stop)
            Button(VoltString("volt_fuel_other_stations")) { replaced = Replaced(index: index, stop: stop) }
          }
        }
        if let coverage = VoltTexts.coverage(plan) { Text(coverage).foregroundColor(.voltWarning) }
        if !plan.stops.isEmpty {
          Section {
            VoltMainButton(title: VoltString("volt_a6_add_stop")) {
              refuel.add()
              close()
            }
          } footer: {
            Text(VoltTexts.source(plan))
          }
        }
      } else {
        ProgressView().frame(maxWidth: .infinity)
      }
      Button(VoltString("volt_fuel_prefs")) { isChoosingPrefs = true }
        .sheet(isPresented: $isChoosingPrefs) { RefuelPrefsView(refuel: refuel) }
    }
    .sheet(item: $replaced) { OtherStationsView(refuel: refuel, index: $0.index, stop: $0.stop) }
  }
}

private struct RefuelStopRow: View {
  let stop: PhoneRefuelStop

  var body: some View {
    VStack(alignment: .leading, spacing: 2) {
      Text(VoltTexts.place(stop)).fontWeight(.semibold).foregroundColor(.voltText)
      Text(VoltTexts.detail(stop)).font(.subheadline).foregroundColor(.voltSecondary)
    }
    .accessibilityElement(children: .combine)
  }
}

/// The stations that can take the place of the advised one, by three rankings.
private struct OtherStationsView: View {
  let refuel: VoltRefuel
  let index: Int
  let stop: PhoneRefuelStop
  @Environment(\.dismiss) private var dismiss
  @State private var rank: PhoneRefuelRank

  init(refuel: VoltRefuel, index: Int, stop: PhoneRefuelStop) {
    self.refuel = refuel
    self.index = index
    self.stop = stop
    _rank = State(initialValue: refuel.prefs.rank)
  }

  var body: some View {
    NavigationView {
      VoltList {
        Picker(VoltString("volt_fuel_rank_title"), selection: $rank) {
          ForEach(PhoneRefuelRank.entries, id: \.self) { Text(VoltTexts.rank($0)) }
        }
        .pickerStyle(.segmented)
        ForEach(refuel.plan?.others(index: Int32(index), by: rank) ?? [], id: \.id) { other in
          Button {
            if other.id != stop.id { refuel.pick(other, insteadOf: stop) }
            dismiss()
          } label: {
            HStack {
              RefuelStopRow(stop: other)
              Spacer()
              if other.id == stop.id { Image(systemName: "checkmark").foregroundColor(.voltBrand) }
            }
          }
          .accessibilityAddTraits(other.id == stop.id ? .isSelected : [])
        }
      }
      .navigationTitle(VoltString("volt_fuel_other_stations"))
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } }
      }
    }
    .navigationViewStyle(.stack)
  }
}

/// What the driver prefers at the pump.
private struct RefuelPrefsView: View {
  let refuel: VoltRefuel
  @Environment(\.dismiss) private var dismiss
  @State private var preferred: Set<String>
  @State private var avoided: Set<String>
  @State private var detour: String
  @State private var liters: String
  @State private var rank: PhoneRefuelRank
  @State private var acceptsE10: Bool
  @State private var supermarkets: Bool

  init(refuel: VoltRefuel) {
    self.refuel = refuel
    let prefs = refuel.prefs
    _preferred = State(initialValue: Set(prefs.preferredBrands))
    _avoided = State(initialValue: Set(prefs.avoidedBrands))
    _detour = State(initialValue: Self.shown(prefs.maxDetourMin))
    _liters = State(initialValue: Self.shown(prefs.liters))
    _rank = State(initialValue: prefs.rank)
    _acceptsE10 = State(initialValue: prefs.acceptsE10)
    _supermarkets = State(initialValue: prefs.supermarkets)
  }

  private static func shown(_ value: Double) -> String { value > 0 ? VoltTexts.number(value) : "" }

  var body: some View {
    NavigationView {
      form
        .navigationTitle(VoltString("volt_fuel_prefs"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
          ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } }
          ToolbarItem(placement: .confirmationAction) {
            Button(VoltString("volt_form_save")) {
              save()
              dismiss()
            }
          }
        }
    }
    .navigationViewStyle(.stack)
  }

  private var form: some View {
    VoltList {
      Picker(VoltString("volt_fuel_rank_title"), selection: $rank) {
        ForEach(PhoneRefuelRank.entries, id: \.self) { Text(VoltTexts.rank($0)) }
      }
      Section {
        brands("volt_fuel_brands_preferred", $preferred)
        brands("volt_fuel_brands_avoided", $avoided)
        if supermarkets || refuel.knowsSupermarkets {
          Toggle(VoltString("volt_fuel_supermarkets"), isOn: $supermarkets)
        }
      }
      Section(VoltString("volt_fuel_max_detour")) { number($detour) }
      Section(VoltString("volt_fuel_usual_liters")) { number($liters) }
      Toggle(VoltString("volt_fuel_accepts_e10"), isOn: $acceptsE10)
    }
  }

  private func number(_ text: Binding<String>) -> some View {
    TextField("", text: text).keyboardType(.decimalPad)
  }

  private func brands(_ title: String, _ chosen: Binding<Set<String>>) -> some View {
    NavigationLink {
      BrandsView(names: Array(Set(refuel.brands).union(chosen.wrappedValue)).sorted(), chosen: chosen)
        .navigationTitle(VoltString(title))
    } label: {
      VStack(alignment: .leading, spacing: 2) {
        Text(VoltString(title))
        Text(chosen.wrappedValue.isEmpty ? VoltString("volt_choice_none") :
          chosen.wrappedValue.sorted().joined(separator: ", "))
          .font(.subheadline).foregroundColor(.voltSecondary)
      }
    }
  }

  private func save() {
    refuel.prefs = PhoneRefuelPrefs(preferredBrands: preferred.subtracting(avoided).sorted(),
                                    avoidedBrands: avoided.sorted(),
                                    maxDetourMin: max(VoltTexts.typedNumber(detour) ?? 0, 0),
                                    liters: max(VoltTexts.typedNumber(liters) ?? 0, 0),
                                    rank: rank, acceptsE10: acceptsE10, supermarkets: supermarkets)
  }
}

private struct BrandsView: View {
  let names: [String]
  @Binding var chosen: Set<String>

  var body: some View {
    VoltList {
      ForEach(names, id: \.self) { name in
        Button {
          if chosen.contains(name) { chosen.remove(name) } else { chosen.insert(name) }
        } label: {
          HStack {
            Text(name).foregroundColor(.voltText)
            Spacer()
            if chosen.contains(name) { Image(systemName: "checkmark").foregroundColor(.voltBrand) }
          }
        }
        .accessibilityAddTraits(chosen.contains(name) ? .isSelected : [])
      }
    }
  }
}
