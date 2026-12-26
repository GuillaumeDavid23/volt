import Combine
import VoltEvCore

/// « Cartes autour de vous ». The rules are in the Kotlin code shared with Android (PhoneMaps.kt); nothing is
/// downloaded before the user presses the button. Main thread only.
final class VoltNearbyMaps: NSObject, ObservableObject {
  static let radii = PhoneNearbyMaps.companion.radii.map(\.intValue)
  static let maxMaps = PhoneNearbyMaps.companion.maxMaps
  static let maxBytes = PhoneNearbyMaps.companion.maxBytes
  static let marginBytes = PhoneNearbyMaps.companion.marginBytes
  private static let radiusKey = "volt_nearby_radius_km"

  @Published private(set) var sections: [PhoneMapSection] = []
  @Published private(set) var plan: EvMapBatchPlan
  @Published var radius: Int {
    didSet {
      UserDefaults.standard.set(radius, forKey: Self.radiusKey)
      search()
    }
  }

  let position = VoltPosition()
  private let core: PhoneNearbyMaps
  private let testers: VoltTesters
  let packs: VoltPacks
  private var searched: CLLocation?
  private var subscriptions: Set<AnyCancellable> = []

  init(testers: VoltTesters, packs: VoltPacks, storage: PhoneMapStorage = VoltMapStorage()) {
    self.testers = testers
    self.packs = packs
    core = PhoneNearbyMaps(storage: storage, proposed: testers.core.departments)
    plan = core.plan
    let saved = UserDefaults.standard.integer(forKey: Self.radiusKey)
    radius = Self.radii.contains(saved) ? saved : Int(PhoneNearbyMaps.companion.defaultRadius)
    super.init()
    search()
    Storage.shared().add(self)
    // The first position, then only one that is somewhere else.
    position.$location.sink { [weak self] location in
      guard let self, let location, searched.map({ $0.distance(from: location) > 1000 }) ?? true else { return }
      search(at: location)
    }
    .store(in: &subscriptions)
    // The size of the detailed search comes from the server.
    packs.$state.dropFirst().receive(on: DispatchQueue.main).sink { [weak self] _ in self?.show() }
      .store(in: &subscriptions)
  }

  private func search(at location: CLLocation? = nil) {
    let location = location ?? position.location
    searched = location
    core.search(here: location.map { PhoneSpot(latitude: $0.coordinate.latitude, longitude: $0.coordinate.longitude) },
                radiusKm: Int32(radius))
    show()
    let offered = sections.filter { $0.kind == .toDownload }.flatMap(\.maps).map(\.id)
    if !offered.isEmpty { packs.check(offered) }
  }

  private func show() {
    sections = core.sections
    core.searchBytes = packs.missingBytes(core.plan.selected.map(\.id))
    plan = core.plan
  }

  func tick(_ map: PhoneNearbyMap) {
    core.tick(id: map.id, isOn: !map.isTicked)
    show()
  }

  /// What the search found, a line each.
  var status: String {
    guard position.location != nil else {
      return VoltString(position.isRefused ? "volt_nearby_no_location" : "volt_nearby_locating")
    }
    let found = Int(core.foundCount), queued = Int(core.queuedCount)
    let text = if found == 0 {
      VoltString("volt_nearby_none", radius)
    } else if core.isAnyOffered {
      VoltString("volt_nearby_found", found, radius, Int(core.presentCount))
    } else if queued > 0 {
      VoltString("volt_nearby_coming", found, radius, queued)
    } else {
      VoltString("volt_nearby_all_present", found, radius)
    }
    let old = position.oldMinutes.map { VoltString("volt_nearby_last_position", "\($0) min") }
    return VoltTexts.lines([old, text]) ?? text
  }

  /// With the detailed search of the maps chosen.
  var totalBytes: Int64 { plan.totalBytes + core.searchBytes }

  /// Asks for the maps chosen and their detailed search: the storage still checks the space and the mobile data.
  func download() {
    packs.bring(plan.selected.map(\.id), onMobile: plan.usesMobileData)
    let absent = plan.selected.filter { $0.state == .absent }.map(\.id)
    let outdated = plan.selected.filter { $0.state == .outdated }.map(\.id)
    if !absent.isEmpty { Storage.shared().downloadMaps(absent, onSuccess: nil) }
    outdated.forEach { Storage.shared().updateNode($0) }
    // The queue remembers them now.
    testers.core.departments = []
  }
}

extension VoltNearbyMaps: StorageObserver {
  func processCountryEvent(_: String) {
    core.refresh()
    show()
  }
}

/// The maps of the phone and of the list, for the shared code.
final class VoltMapStorage: NSObject, PhoneMapStorage {
  private let storage = Storage.shared()

  /// The map of where the phone is; false when its position is unknown.
  static func hasMapHere() -> Bool {
    guard let here = LocationManager.lastLocation()?.coordinate else { return false }
    let storage = Storage.shared()
    let id = storage.voltMapId(at: here)
    return id.isEmpty ? storage.haveDownloadedCountries()
      : [.onDisk, .onDiskOutOfDate].contains(storage.attributes(forCountry: id).mapStatus)
  }

  func mapsAt(points: [PhoneSpot]) -> [String] {
    points.map { storage.voltMapId(at: CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude)) }
  }

  func map(id: String) -> PhoneMapState? {
    guard storage.hasVoltMap(id) else { return nil }
    let state: EvRegionState = switch storage.attributes(forCountry: id).mapStatus {
    case .onDisk: .installed
    case .onDiskOutOfDate: .outdated
    case .downloading, .inQueue, .applying: .inQueue
    default: .absent
    }
    let isOffered = state == .absent || state == .outdated
    return PhoneMapState(name: storage.name(forCountry: id), state: state,
                         downloadBytes: isOffered ? Int64(storage.downloadSize(forCountry: id)) : 0)
  }

  func freeBytes() -> Int64 {
    let folder = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    let values = try? folder.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
    return values?.volumeAvailableCapacityForImportantUsage ?? 0
  }

  func network() -> EvNetworkKind {
    switch NetworkPolicy.shared().connectionType {
    case .wifi: .wifi
    case .cellular: .mobile
    default: .offline
    }
  }
}
