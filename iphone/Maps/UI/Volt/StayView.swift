import SwiftUI
import VoltEvCore

/// « À destination »: whether the car can charge there, and the way back. Only the question matters, the rest helps.
struct StayView: View {
  let charging: VoltCharging
  let done: () -> Void

  @State private var onSite: PhoneOnSite
  @State private var drivesBack: Bool
  @State private var hours: String
  @State private var power: String

  init(charging: VoltCharging, stay: PhoneStayView, done: @escaping () -> Void) {
    self.charging = charging
    self.done = done
    _onSite = State(initialValue: stay.onSite)
    _drivesBack = State(initialValue: stay.drivesBack)
    _hours = State(initialValue: stay.hours > 0 ? VoltTexts.number(stay.hours) : "")
    _power = State(initialValue: stay.kw > 0 ? VoltTexts.number(stay.kw) : "")
  }

  var body: some View {
    VoltList {
      Section(header: Text(VoltString("volt_a6_ask_charge_there_unnamed"))) {
        answer(.yes, "volt_a6_yes")
        answer(.no, "volt_a6_no")
        answer(.unknown, "volt_a6_do_not_know")
      }
      Section {
        Toggle(VoltString("volt_stay_return"), isOn: $drivesBack)
        figure("volt_stay_hours", $hours)
        figure("volt_stay_kw", $power)
      }
      Section {
        VoltMainButton(title: L("save")) {
          charging.say(onSite, kw: VoltTexts.typedNumber(power) ?? 0, hours: VoltTexts.typedNumber(hours) ?? 0,
                       drivesBack: drivesBack)
          done()
        }
      }
    }
    .accessibilityIdentifier("stay")
  }

  private func answer(_ value: PhoneOnSite, _ key: String) -> some View {
    Button {
      onSite = value
    } label: {
      HStack {
        Text(VoltString(key)).foregroundColor(.voltText)
        Spacer()
        if onSite == value { Image(systemName: "checkmark").foregroundColor(.voltBrand) }
      }
    }
    .accessibilityAddTraits(onSite == value ? .isSelected : [])
  }

  private func figure(_ key: String, _ text: Binding<String>) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(VoltString(key)).font(.footnote).foregroundColor(.voltSecondary)
      TextField("", text: text)
        .keyboardType(.decimalPad)
        .accessibilityLabel(VoltString(key))
    }
  }
}

extension VoltTexts {
  /// « Sur place : vous pouvez recharger · ≈ 80 % en repartant · assez d’énergie pour le retour »
  static func stay(_ stay: PhoneStayView) -> String {
    let site = switch stay.onSite {
    case .yes: "volt_stay_yes"
    case .no: "volt_stay_no"
    case .unknown: "volt_stay_unknown"
    default: "volt_stay_unsaid"
    }
    let back: String? = switch stay.wayBack {
    case .covered: "volt_stay_back_covered"
    case .needsCharge: "volt_stay_back_charge"
    case .toCheck: "volt_stay_back_check"
    default: nil
    }
    return join([VoltString(site), stay.leavingPercent.map { VoltString("volt_stay_leaving", $0.intValue) },
                 back.map { VoltString($0) }])
  }
}
