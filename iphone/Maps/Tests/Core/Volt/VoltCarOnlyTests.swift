@testable import VoltNav__Debug_
import XCTest

final class VoltCarOnlyTests: XCTestCase {
  override func tearDown() {
    MockTrackRecorder.reset()
    Router.reset()
    VoltCarOnly.applyAtStart()
    super.tearDown()
  }

  func testWhatWasLeftOnIsTurnedOffAtStart() {
    MWMRouter.setType(.pedestrian)
    MapOverlayManager.setTransitEnabled(true)
    MapOverlayManager.setOutdoorEnabled(true)
    MapOverlayManager.setHikingEnabled(true)
    MapOverlayManager.setCyclingEnabled(true)

    VoltCarOnly.applyAtStart()

    XCTAssertEqual(MWMRouter.type(), .vehicle)
    XCTAssertFalse(MapOverlayManager.transitEnabled())
    XCTAssertFalse(MapOverlayManager.outdoorEnabled())
    XCTAssertFalse(MapOverlayManager.hikingEnabled())
    XCTAssertFalse(MapOverlayManager.cyclingEnabled())
  }

  func testOnlyTheCarIsOffered() {
    XCTAssertEqual(MWMRouterType.offered, [.vehicle])
    for mode in [NavigationDashboard.PlanningMode.default, .navigateTrack] {
      XCTAssertEqual(mode.transportOptions, [.vehicle])
    }
  }

  func testTheRecordingLeftRunningIsSavedNotDiscarded() {
    let recorder = TrackRecordingManager(trackRecorder: MockTrackRecorder.self,
                                         locationService: MockLocationService.self,
                                         activityManager: nil)
    VoltCarOnly.save(recorder)
    XCTAssertFalse(MockTrackRecorder.saveTrackRecordingCalled)

    MockTrackRecorder.trackRecordingIsEnabled = true
    MockTrackRecorder.saveResult = true
    VoltCarOnly.save(recorder)
    XCTAssertTrue(MockTrackRecorder.saveTrackRecordingCalled)
    XCTAssertFalse(MockTrackRecorder.discardTrackRecordingCalled)
    XCTAssertFalse(recorder.isActive())
  }

  func testATrackRecordedOnFootIsFollowedByCar() {
    Router.profile = .pedestrian
    XCTAssertEqual(VoltCarOnly.follow(1, router: Router.self), .ok)
    XCTAssertEqual(Router.profile, .vehicle)
    XCTAssertEqual(Router.changes, 1)

    XCTAssertEqual(VoltCarOnly.follow(1, router: Router.self), .ok)
    XCTAssertEqual(Router.changes, 1)

    Router.profile = .bicycle
    Router.result = .busy
    XCTAssertEqual(VoltCarOnly.follow(1, router: Router.self), .busy)
    XCTAssertEqual(Router.changes, 1)
  }

  private final class Router: MWMRouter {
    static var profile: MWMRouterType = .vehicle
    static var result: MWMFollowTrackResult = .ok
    static var changes = 0

    static func reset() {
      profile = .vehicle
      result = .ok
      changes = 0
    }

    override class func navigateTrack(_: MWMTrackID) -> MWMFollowTrackResult { result }
    override class func renderType() -> MWMRouterType { profile }
    override class func setFollowTrackProfile(_ type: MWMRouterType) -> MWMFollowTrackResult {
      profile = type
      changes += 1
      return .ok
    }
  }
}
