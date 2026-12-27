import SwiftUI
import VoltEvCore

/// « Zones à éviter »: volt_screen_avoid.xml of Android.
struct AvoidAreasView: View {
  @ObservedObject var avoids: VoltAvoids

  /// The last one deleted, to put back.
  @State private var removed: (area: PhoneAvoidArea, position: Int)?

  var body: some View {
    let areas = avoids.areas
    VoltList {
      Section(footer: Text(VoltString("volt_avoid_intro"))) {
        Button(VoltString("volt_avoid_add")) { VoltScreens.openAvoidForm() }
          .foregroundColor(.voltBrand)
          .accessibilityIdentifier("addAvoidArea")
      }
      if let removed {
        Section {
          Text(VoltString("volt_avoid_deleted", removed.area.name)).foregroundColor(.voltText)
          Button(VoltString("volt_avoid_put_back")) {
            avoids.restore(removed.area, at: removed.position)
            self.removed = nil
          }
          .foregroundColor(.voltBrand)
        }
      }
      if areas.isEmpty {
        Text(VoltString("volt_avoid_empty")).foregroundColor(.voltSecondary)
      }
      ForEach(Array(areas.enumerated()), id: \.element.id) { position, area in
        Section { row(area, position) }
      }
    }
    .accessibilityIdentifier("avoidAreas")
  }

  @ViewBuilder private func row(_ area: PhoneAvoidArea, _ position: Int) -> some View {
    Toggle(isOn: Binding(get: { area.enabled }, set: { avoids.setEnabled(area, $0) })) {
      VStack(alignment: .leading, spacing: 2) {
        Text(area.name).foregroundColor(.voltText)
        Text(VoltTexts.detail(area)).font(.footnote).foregroundColor(.voltSecondary)
      }
    }
    Button(VoltString(area.strict ? "volt_avoid_make_prefer" : "volt_avoid_make_strict")) {
      avoids.setStrict(area, !area.strict)
    }
    .foregroundColor(.voltBrand)
    Button(VoltString("volt_avoid_delete"), role: .destructive) {
      if avoids.remove(area) { removed = (area, position) }
    }
  }
}

/// A new area, around the centre the map had when the form opened.
struct AvoidAreaForm: View {
  let avoids: VoltAvoids
  let center: CLLocationCoordinate2D

  @State private var name = ""
  @State private var radius = 1000.0
  @State private var hours = 0
  @State private var isStrict = true

  var body: some View {
    VoltList {
      Section(header: Text(VoltString("volt_avoid_add"))) {
        TextField(VoltString("volt_avoid_name_hint"), text: $name)
        Picker(VoltString("volt_avoid_radius"), selection: $radius) {
          ForEach([500.0, 1000, 2000, 5000], id: \.self) { Text(VoltTexts.radius($0)).tag($0) }
        }
        Picker(VoltString("volt_avoid_duration"), selection: $hours) {
          Text(VoltString("volt_avoid_permanent")).tag(0)
          Text(VoltString("volt_avoid_24h")).tag(24)
          Text(VoltString("volt_avoid_7d")).tag(7 * 24)
        }
        Toggle(VoltString("volt_avoid_strict"), isOn: $isStrict)
      }
      Section {
        VoltMainButton(title: L("save"), action: add)
      }
    }
  }

  private func add() {
    let typed = name.trimmingCharacters(in: .whitespacesAndNewlines)
    let name = typed.isEmpty ? VoltString("volt_avoid_default_name", center.latitude, center.longitude) : typed
    guard avoids.add(at: center, name: name, radius: radius, isStrict: isStrict, hours: hours) else { return }
    Toast.show(withText: VoltString("volt_avoid_added", name))
    VoltScreens.goBack()
  }
}
