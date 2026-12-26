import SwiftUI
import VoltEvCore

/// The nearest chargers or fuel stations: a tap starts the route.
struct NearestStopsView: View {
  let kind: PhoneNearestKind
  let stops: [PhoneNear]
  let staleMinutes: Int?
  let go: (PhoneNear) -> Void
  /// The search of the map, which has the stations without a price.
  let search: () -> Void

  @State private var showsAll = false

  private var shown: [PhoneNear] {
    showsAll ? stops : Array(stops.prefix(Int(PhoneNearest.companion.FIRST)))
  }

  var body: some View {
    VoltList {
      Section(footer: VoltTexts.note(kind, staleMinutes: staleMinutes).map(Text.init)) {
        ForEach(Array(shown.enumerated()), id: \.offset) { _, stop in row(stop) }
      }
      if kind == .fuel {
        Button(VoltString("volt_nearest_more"), action: search)
      } else if shown.count < stops.count {
        Button(VoltString("volt_nearest_more")) { showsAll = true }
      }
    }
    .accessibilityIdentifier("nearestStops")
  }

  private func row(_ stop: PhoneNear) -> some View {
    Button { go(stop) } label: {
      HStack(spacing: 12) {
        Image(systemName: kind.symbol).foregroundColor(.voltBrand).accessibilityHidden(true)
        VStack(alignment: .leading, spacing: 3) {
          Text(VoltTexts.name(stop)).font(.headline).foregroundColor(.voltText)
          Text(VoltTexts.detail(stop)).font(.subheadline).foregroundColor(.voltSecondary)
          if let warning = VoltTexts.warning(stop) {
            Text(warning).font(.subheadline).foregroundColor(.voltWarning)
          }
        }
      }
      .padding(.vertical, 4)
    }
  }
}

extension PhoneNearestKind {
  var symbol: String { self == .charger ? "bolt.fill" : "fuelpump.fill" }
}

extension EvShortcutKind {
  var symbol: String { self == .home ? "house.fill" : "briefcase.fill" }
}
