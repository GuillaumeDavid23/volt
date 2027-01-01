import SwiftUI
import UniformTypeIdentifiers
import VoltEvCore

/// Where the detailed search of the maps stands, and what the user can do about it: the card of VoltOfflineCard.
struct SearchPacksStatus: View {
  @ObservedObject var packs: VoltPacks

  var body: some View {
    Section {
      if packs.state.isRunning, packs.state.totalBytes > 0 {
        let done = Double(packs.state.doneBytes) / Double(packs.state.totalBytes)
        // 100 % once the files are installed, not before.
        ProgressView(value: done) { Text(VoltString("volt_offline_running", min(99, Int(done * 100)))) }
          .foregroundColor(.voltText)
      }
      Text(packs.text).foregroundColor(isHeldUp ? .voltWarning : .voltSecondary)
      action.foregroundColor(.voltBrand)
    } header: {
      Text(VoltString("volt_places_title"))
    }
  }

  private var isHeldUp: Bool { [.unreachable, .noSpace, .denied, .needsUpdate].contains(packs.part) }

  @ViewBuilder private var action: some View {
    if packs.state.isRunning {
      Button(VoltString("volt_offline_pause")) { packs.stop() }
    } else {
      switch packs.part {
      case .waitingWifi, .available: Button(VoltString("volt_offline_resume")) { packs.downloadNow() }
      case .unreachable, .noSpace: Button(VoltString("volt_offline_retry")) { packs.downloadNow() }
      case .denied: Button(VoltString("volt_offline_invitation")) { VoltScreens.openTesters() }
      default: EmptyView()
      }
    }
  }
}

/// « Recherche hors ligne »: the packs on the iPhone. VoltPlacesActivity of Android.
struct SearchPacksView: View {
  @ObservedObject var packs: VoltPacks
  @State private var deleted: PhonePack?
  @State private var isChoosing = false
  @State private var imported: String?

  var body: some View {
    VoltList {
      Section {
        Toggle(VoltString("volt_places_enabled"), isOn: $packs.isOn)
      } footer: {
        Text(count)
      }
      if packs.hasMaps { SearchPacksStatus(packs: packs) }
      if !packs.state.packs.isEmpty {
        Section {
          ForEach(packs.state.packs, id: \.id, content: row)
        } footer: {
          Text(VoltString("volt_ios_packs_hint"))
        }
      }
      Section {
        Button(VoltString(packs.isImporting ? "volt_places_importing" : "volt_places_import")) { isChoosing = true }
          .foregroundColor(.voltBrand)
          .disabled(packs.isImporting)
      }
    }
    // Any file: a pack has no type of its own, and the core says what it is.
    .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.data], allowsMultipleSelection: true) { result in
      guard case .success(let files) = result, !files.isEmpty else { return }
      packs.add(files) { imported = $0 }
    }
    .background(EmptyView().alert(imported ?? "", isPresented: isTold) { Button(L("ok"), role: .cancel) {} })
    .alert(deleted.map { VoltString("volt_places_delete_title", $0.name) } ?? "", isPresented: isDeleting) {
      Button(VoltString("volt_places_delete"), role: .destructive) { deleted.map(packs.delete) }
      Button(L("cancel"), role: .cancel) {}
    }
    .accessibilityIdentifier("searchPacks")
  }

  private var isDeleting: Binding<Bool> { Binding { deleted != nil } set: { if !$0 { deleted = nil } } }

  private var isTold: Binding<Bool> { Binding { imported != nil } set: { if !$0 { imported = nil } } }

  private var count: String {
    let count = packs.state.packs.count
    return if count == 0 {
      VoltString("volt_ios_packs_none")
    } else if packs.isOn {
      VoltPlural("volt_places_count", count)
    } else {
      VoltString("volt_places_off")
    }
  }

  private func row(_ pack: PhonePack) -> some View {
    let title = if pack.isAddresses {
      "volt_addresses_row_title"
    } else if pack.isOsmLayer {
      "volt_places_osm_row_title"
    } else {
      "volt_places_row_title"
    }
    let summary = pack.isAddresses ? "volt_addresses_row_summary" : "volt_places_row_summary"
    return Button { deleted = pack } label: {
      VStack(alignment: .leading, spacing: 2) {
        Text(VoltString(title, pack.name, Int(pack.count))).foregroundColor(.voltText)
        Text(VoltString(summary, pack.date, pack.attribution)).font(.footnote).foregroundColor(.voltSecondary)
      }
    }
    .accessibilityHint(VoltString("volt_places_delete"))
  }
}
