/// VoltNav is a car app: walking, cycling, public transport, the straight line, track recording and the layers of
/// Organic Maps for them are not offered, as VoltCarOnly.kt on Android. What was left on is closed here without losing
/// anything: the running recording becomes a saved track. The engine, the map data and the saved tracks do not change.
@objc(MWMVoltCarOnly)
final class VoltCarOnly: NSObject {
  private static var waiting: VoltCarOnly?

  /// The only layer left is the satellite background, once its server is set. Without it, there is nothing to choose.
  @objc static var offersLayers: Bool { !Settings.backgroundTilesURL().isEmpty }

  /// Before the map is drawn: it reads the public transport layer and the route type as they were saved.
  @objc static func applyAtStart() {
    // MWMRouter.setType() would see the car until the engine reads the saved type, a moment later.
    RoutingManager.routingManager.apply(routeType: .vehicle)
    MapOverlayManager.setTransitEnabled(false)
    if MapOverlayManager.outdoorEnabled() { MapOverlayManager.setOutdoorEnabled(false) }
    if MapOverlayManager.hikingEnabled() { MapOverlayManager.setHikingEnabled(false) }
    if MapOverlayManager.cyclingEnabled() { MapOverlayManager.setCyclingEnabled(false) }
  }

  /// Saves the recording left running, once the lists are read: before that, it would go to a second « My places ».
  @objc static func finishRecording() {
    guard TrackRecordingManager.shared.isActive() else { return }
    if BookmarksManager.shared().areBookmarksLoaded() {
      save()
    } else {
      let observer = VoltCarOnly()
      waiting = observer
      BookmarksManager.shared().add(observer)
    }
  }

  static func save(_ recorder: TrackRecordingManager = .shared) {
    guard recorder.isActive() else { return }
    recorder.stopAndSave { result in
      if case .success = result { Toast.show(withText: VoltString("volt_recording_saved")) }
    }
  }

  /// Follows a saved track. It is driven, even when it was recorded on foot or by bike.
  static func follow(_ trackId: MWMTrackID, router: MWMRouter.Type = MWMRouter.self) -> MWMFollowTrackResult {
    let result = router.navigateTrack(trackId)
    guard result == .ok, router.renderType() != .vehicle else { return result }
    return router.setFollowTrackProfile(.vehicle)
  }
}

extension VoltCarOnly: BookmarksObserver {
  func onBookmarksLoadFinished() {
    BookmarksManager.shared().remove(self)
    Self.waiting = nil
    Self.save()
  }
}

extension MWMRouterType {
  /// The route types with a button.
  static let offered: [MWMRouterType] = [.vehicle]
}
