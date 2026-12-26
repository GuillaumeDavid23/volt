import SwiftUI
import VoltEvCore

/// « Cartes autour de vous »: the maps within 25, 50 or 100 km, their size, and one confirmed download.
/// VoltNearbyMapsActivity of Android.
struct NearbyMapsView: View {
  @StateObject private var maps: VoltNearbyMaps
  @State private var isConfirming = false
  private let downloaded: () -> Void
  private let outside = Storage.shared().voltNamesOutsideTheList.sorted()

  /// [downloaded]: once the download is asked for.
  init(testers: VoltTesters, packs: VoltPacks, downloaded: @escaping () -> Void) {
    _maps = StateObject(wrappedValue: VoltNearbyMaps(testers: testers, packs: packs))
    self.downloaded = downloaded
  }

  var body: some View {
    VoltList {
      Section {
        Picker(VoltString("volt_nearby_radius"), selection: $maps.radius) {
          ForEach(VoltNearbyMaps.radii, id: \.self) { Text(VoltString("volt_nearby_km", $0)).tag($0) }
        }
        .pickerStyle(.segmented)
        Text(maps.status).foregroundColor(.voltSecondary)
        if maps.position.isRefused {
          Button(VoltString("volt_nearby_allow_location")) {
            URL(string: UIApplication.openSettingsURLString).map { UIApplication.shared.open($0) }
          }
          .foregroundColor(.voltBrand)
        }
      } header: {
        Text(VoltString("volt_nearby_radius"))
      }
      ForEach(maps.sections, id: \.kind.name) { section in
        Section(header: Text(VoltString(Self.title(section.kind)))) {
          ForEach(section.maps, id: \.id, content: row)
        }
      }
      download
      if maps.packs.hasMaps { SearchPacksStatus(packs: maps.packs) }
      if !outside.isEmpty {
        Section(header: Text(VoltString("volt_nearby_outside_title"))) {
          Text(outside.joined(separator: ", ")).foregroundColor(.voltText)
          Text(VoltPlural("volt_nearby_outside", outside.count)).font(.footnote).foregroundColor(.voltSecondary)
        }
      }
    }
    .onAppear {
      // The user is looking for the maps around: the position is needed now.
      LocationManager.asksLater = false
      LocationManager.start()
    }
    .alert(VoltString("volt_nearby_over_limit_title"), isPresented: $isConfirming) {
      Button(VoltString("volt_nearby_over_limit_confirm"), action: start)
      Button(L("cancel"), role: .cancel) {}
    } message: {
      Text(VoltString("volt_nearby_over_limit_message", maps.plan.selected.count, Self.size(maps.totalBytes),
                      Int(VoltNearbyMaps.maxMaps), Self.size(VoltNearbyMaps.maxBytes)))
    }
    .accessibilityIdentifier("nearbyMaps")
  }

  private static func size(_ bytes: Int64) -> String { formattedSize(UInt64(max(0, bytes))) }

  private static func title(_ kind: EvNearbySection) -> String {
    switch kind {
    case .onPhone: "volt_garage_a45_maps_downloaded"
    case .inProgress: "volt_garage_a45_maps_queued"
    default: "volt_garage_a45_maps_offered"
    }
  }

  @ViewBuilder private func row(_ map: PhoneNearbyMap) -> some View {
    let isOffered = map.state == .absent || map.state == .outdated
    let label = HStack {
      VStack(alignment: .leading, spacing: 2) {
        Text(map.name).foregroundColor(.voltText)
        Text(VoltString("volt_garage_a45_maps_row", Self.place(map), state(map)))
          .font(.footnote).foregroundColor(.voltSecondary)
      }
      Spacer()
      if isOffered {
        Image(systemName: map.isTicked ? "checkmark.circle.fill" : "circle").foregroundColor(.voltBrand)
      } else if map.state == .installed {
        Image(systemName: "checkmark").foregroundColor(.voltSecondary).accessibilityHidden(true)
      }
    }
    if isOffered {
      Button { maps.tick(map) } label: { label }.accessibilityAddTraits(map.isTicked ? .isSelected : [])
    } else {
      label.accessibilityElement(children: .combine)
    }
  }

  private static func place(_ map: PhoneNearbyMap) -> String {
    guard let km = map.distanceKm.map({ Int($0.doubleValue.rounded()) }) else {
      return VoltString("volt_nearby_proposed")
    }
    return km == 0 ? VoltString("volt_nearby_here") : VoltString("volt_nearby_km", km)
  }

  private func state(_ map: PhoneNearbyMap) -> String {
    switch map.state {
    case .absent: Self.size(map.downloadBytes)
    case .outdated: VoltString("volt_nearby_update", Self.size(map.downloadBytes))
    case .inQueue: VoltString("volt_nearby_queued")
    default: maps.packs.text(ofMap: map.id) ?? VoltString("volt_nearby_installed")
    }
  }

  private var download: some View {
    let plan = maps.plan, count = plan.selected.count
    let title = count == 0 ? VoltString("volt_nearby_download_none")
      : VoltPlural("volt_nearby_download", count, Self.size(maps.totalBytes))
    return Section {
      if count > 0 { Text(summary).foregroundColor(plan.canDownload ? .voltText : .voltWarning) }
      VoltMainButton(title: title) {
        if plan.overLimits.isEmpty { start() } else { isConfirming = true }
      }
      .disabled(!plan.canDownload)
    } footer: {
      Text(VoltString("volt_nearby_hint_voltnav"))
    }
  }

  private var summary: String {
    let plan = maps.plan
    switch plan.blocker {
    case .notEnoughSpace?: return VoltString("volt_nearby_no_space", Self.size(VoltNearbyMaps.marginBytes))
    case .offline?: return VoltString("volt_nearby_offline")
    default:
      let network = plan.usesMobileData ? "volt_nearby_summary_mobile" : "volt_nearby_summary_wifi"
      let base = VoltString(network, Self.size(maps.totalBytes), Self.size(plan.freeBytesAfter))
      return VoltTexts.lines([base, maps.packs.text(choosing: plan.selected.map(\.id)),
                              plan.overLimits.isEmpty ? nil : VoltString("volt_nearby_over_limit_hint")]) ?? base
    }
  }

  private func start() {
    maps.download()
    downloaded()
  }
}
