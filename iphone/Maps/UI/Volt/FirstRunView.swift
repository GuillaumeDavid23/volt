import SwiftUI
import VoltEvCore

/// One screen, one question, one main button: presentation, vehicle, maps, then the map. VoltFirstRunActivity of
/// Android.
struct FirstRunView: View {
  @ObservedObject var run: VoltFirstRun
  @ObservedObject var garage: VoltVehicles
  @ObservedObject var testers: VoltTesters

  var body: some View {
    VStack(spacing: 0) {
      HStack {
        Button { run.back() } label: {
          Image(systemName: "chevron.backward").font(.title3.weight(.semibold)).frame(width: 44, height: 44)
        }
        .foregroundColor(.voltBrand)
        .accessibilityLabel(VoltString("volt_first_run_back"))
        .opacity(run.position > 1 ? 1 : 0)
        ProgressView(value: Double(run.position), total: Double(max(run.count, 1)))
          .tint(.voltBrand)
          .accessibilityLabel(VoltString("volt_first_run_progress", run.position, run.count))
          .opacity(run.count > 1 ? 1 : 0)
        Color.clear.frame(width: 44, height: 44)
      }
      .padding(.horizontal, 8)
      switch run.step {
      case .welcome?: welcome
      case .vehicle?: vehicle
      case .maps?: maps
      default: Spacer()
      }
    }
    .background(Color.voltSurface.ignoresSafeArea())
    .accessibilityIdentifier("firstRun")
  }

  // MARK: - Screens

  private var welcome: some View {
    let isInvited = !testers.core.isTester
    return page(symbol: "location.north.circle.fill", title: "volt_first_run_title",
                text: VoltString("volt_first_run_text"), note: VoltString("volt_first_run_privacy")) {
      VoltMainButton(title: VoltString(isInvited && !testers.core.isEnrolled ? "volt_first_run_no_account" :
          "volt_first_run_start"), action: run.next)
      if isInvited { second("volt_first_run_invited") { VoltScreens.openTesters() } }
    }
  }

  private var vehicle: some View {
    let chosen = garage.activeVehicle
    let text = VoltString(chosen == nil ? "volt_first_run_vehicle_text" : "volt_first_run_vehicle_chosen")
    return page(symbol: "car.fill", title: "volt_welcome_vehicle_title", name: chosen?.name, text: text) {
      if chosen == nil {
        VoltMainButton(title: VoltString("volt_welcome_vehicle_choose"), action: VoltScreens.openPicker)
        second("volt_welcome_vehicle_later", action: run.next)
      } else {
        VoltMainButton(title: VoltString("volt_first_run_continue"), action: run.next)
        second("volt_first_run_vehicle_other", action: VoltScreens.openPicker)
      }
    }
  }

  private var maps: some View {
    let proposed = testers.core.departmentNames.joined(separator: ", ")
    let isRefused = LocationManager.isLocationProhibited(), hasOthers = Storage.shared().haveDownloadedCountries()
    let text = if !proposed.isEmpty {
      VoltString("volt_first_run_maps_proposed", proposed)
    } else {
      VoltString(isRefused ? "volt_first_run_maps_refused" : "volt_first_run_maps_text")
    }
    return page(symbol: "map.fill", title: "volt_first_run_maps_title", text: text,
                note: hasOthers ? VoltString("volt_first_run_maps_other") : nil) {
      if !proposed.isEmpty {
        VoltMainButton(title: VoltString("volt_first_run_maps_see"), action: VoltScreens.openNearbyMaps)
      } else if isRefused {
        VoltMainButton(title: VoltString("volt_first_run_maps_list"), action: VoltScreens.openMapList)
      } else {
        VoltMainButton(title: VoltString("volt_first_run_maps_find"), action: VoltScreens.openNearbyMaps)
      }
      second(hasOthers ? "volt_first_run_continue" : "volt_welcome_vehicle_later", action: run.next)
    }
  }

  // MARK: - Layout

  private func page(symbol: String, title: String, name: String? = nil, text: String, note: String? = nil,
                    @ViewBuilder buttons: () -> some View) -> some View {
    VStack(spacing: 0) {
      ScrollView {
        VStack(spacing: 16) {
          Image(systemName: symbol).font(.system(size: 64)).foregroundColor(.voltBrand).accessibilityHidden(true)
            .padding(.vertical, 32)
          Text(name ?? VoltString(title)).font(.largeTitle.weight(.bold)).foregroundColor(.voltText)
            .accessibilityAddTraits(.isHeader)
          Text(text).foregroundColor(.voltSecondary)
          if let note { Text(note).font(.footnote).foregroundColor(.voltSecondary) }
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: 480)
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 24)
      }
      VStack(spacing: 8, content: buttons).frame(maxWidth: 480).padding(24)
    }
  }

  private func second(_ title: String, action: @escaping () -> Void) -> some View {
    Button(action: action) {
      Text(VoltString(title)).fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 44)
    }
    .foregroundColor(.voltBrand)
  }
}

/// Follows the first run and the screens it opens, over the map until it ends.
final class FirstRunNavigation: NSObject, UINavigationControllerDelegate {
  private let run: VoltFirstRun
  private let testers: VoltTesters

  init(run: VoltFirstRun, testers: VoltTesters) {
    self.run = run
    self.testers = testers
  }

  /// Also the return from the tester, vehicle and maps screens: what they changed decides what comes next.
  func navigationController(_ navigation: UINavigationController, willShow controller: UIViewController,
                            animated: Bool) {
    let isRoot = controller === navigation.viewControllers.first
    navigation.setNavigationBarHidden(isRoot, animated: animated)
    guard isRoot else { return }
    run.refresh()
    if run.step == .welcome, testers.core.isTester { run.next() }
    // A download asked for: the maps screen has its answer, though the maps are not there yet.
    if run.step == .maps, Storage.shared().downloadInProgress() { run.next() }
  }
}
