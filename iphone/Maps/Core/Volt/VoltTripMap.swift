import VoltEvCore

/// What the kept trip asks of the map and its route points on disk. See PhoneResume.kt.
final class VoltTripMap: NSObject, PhoneTripMap {
  private var routing: RoutingManager { .routingManager }

  func hasSavedRoute() -> Bool { MWMRouter.hasSavedRoute() }

  func saveRoute() { routing.saveVoltRoute() }

  func loadRoute() -> Bool {
    guard routing.loadVoltRoute() else { return false }
    MWMRouter.rebuild(withBestRouter: true)
    return true
  }

  func deleteSavedRoute() { routing.deleteSavedRoutePoints() }

  func plan(from: PhoneTripPlace, isPosition: Bool, stops: [PhoneTripPlace], finish: PhoneTripPlace) {
    MWMRouter.setType(.vehicle)
    MWMRouter.removePoints()
    let here = isPosition ? MWMRoutePoint(lastLocationAndType: .start, intermediateIndex: 0) : nil
    let start = PhoneTripPlace(latitude: from.latitude, longitude: from.longitude, title: L("core_my_position"))
    routing.add(routePoint: here ?? point(start, .start))
    for (index, stop) in stops.enumerated() {
      routing.add(routePoint: point(stop, .intermediate, index: index))
    }
    routing.add(routePoint: point(finish, .finish))
    MWMRouter.rebuild(withBestRouter: false)
  }

  func startFromHere() {
    guard let here = MWMRoutePoint(lastLocationAndType: .start, intermediateIndex: 0) else { return }
    if CarPlayService.shared.isCarPlayRoutingActive {
      routing.add(routePoint: here)
      try? routing.buildRoute()
    } else {
      MWMRouter.build(from: here, bestRouter: false)
    }
  }

  func position() -> PhoneFix? {
    guard routing.hasVoltPosition else { return nil }
    return LocationManager.lastLocation().map { PhoneFix.of($0) }
  }

  func isStartPosition() -> Bool { routing.startPoint?.isMyPosition == true }

  func isBuilding() -> Bool { routing.isVoltRouteBuilding }

  private func point(_ place: PhoneTripPlace, _ type: MWMRoutePointType, index: Int = 0) -> MWMRoutePoint {
    let coordinate = CLLocationCoordinate2D(latitude: place.latitude, longitude: place.longitude)
    let point = RoutingManager.voltDestination(at: coordinate, title: place.title)
    point.type = type
    point.intermediateIndex = index
    return point
  }
}

extension PhoneFix {
  static func of(_ location: CLLocation, now: Date = Date()) -> PhoneFix {
    PhoneFix(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude,
             accuracyM: location.horizontalAccuracy,
             // The clock of the satellites may be a little ahead of the one of the phone.
             ageMs: Int64(max(0, now.timeIntervalSince(location.timestamp)) * 1000),
             bearingDeg: location.course, speedMps: location.speed)
  }
}
