@testable import Organic_Maps__Debug_
import XCTest

final class ActionBarViewControllerTests: XCTestCase {
  private struct RouteState {
    var canAddStop = false
    var canReplaceStop = false
    var shouldAppendNewPoints = false
  }

  func test_GivenRouteState_WhenActionBarIsConfigured_ThenShowsMatchingRouteButtons() {
    let full = RouteState()
    let fullReplacing = RouteState(canReplaceStop: true)
    let appendingWithoutRoute = RouteState(shouldAppendNewPoints: true)
    let spare = RouteState(canAddStop: true)
    let spareReplacing = RouteState(canAddStop: true, canReplaceStop: true)
    let spareAppending = RouteState(canAddStop: true, shouldAppendNewPoints: true)

    let cases: [(PlacePageObjectType, RouteState, [ActionBarButtonType])] = [
      (.POI, fullReplacing, [.bookmark, .routeReplaceStop]),
      (.bookmark, fullReplacing, [.bookmark, .routeReplaceStop]),
      (.track, fullReplacing, [.routeReplaceStop, .bookmark, .more, .routeAlongTrack]),
      (.relationTrack, fullReplacing, [.routeReplaceStop, .bookmark, .routeAlongTrack]),
      (.track, spareReplacing, [.routeReplaceStop, .bookmark, .more, .routeAlongTrack]),
      (.relationTrack, spareReplacing, [.routeReplaceStop, .bookmark, .routeAlongTrack]),
      (.POI, spare, [.routeAddStop, .bookmark, .more, .routeTo]),
      (.track, spareAppending, [.routeAddDestination, .bookmark, .more, .routeAlongTrack]),
      (.POI, full, [.bookmark, .more, .routeTo]),
      (.track, full, [.routeTo, .bookmark, .more, .routeAlongTrack]),
      (.bookmark, appendingWithoutRoute, [.bookmark, .routeAddDestination]),
      (.relationTrack, appendingWithoutRoute, [.routeAddDestination, .bookmark, .routeAlongTrack]),
      (.trackRecording, spareReplacing, [.deleteTrackRecording, .saveTrackRecording]),
    ]

    for (index, (objectType, routeState, expectedButtons)) in cases.enumerated() {
      XCTAssertEqual(buttons(for: objectType, routeState), expectedButtons, "Case \(index)")
    }
  }

  func test_GivenRoutingActions_WhenConfigured_ThenOnlyOneIsTheMainButton() throws {
    let cases: [(RouteState, ActionBarButtonType)] = [
      (RouteState(), .routeTo),
      (RouteState(canAddStop: true), .routeTo),
      (RouteState(canReplaceStop: true), .routeReplaceStop),
      (RouteState(shouldAppendNewPoints: true), .routeAddDestination),
    ]
    for (routeState, primary) in cases {
      let actionBar = makeActionBar(data: PlacePageDataStub(objectType: .POI), routeState: routeState)
      try assertColors(actionBar, primary: primary)
    }
  }

  func test_GivenDownloadAndRoutingActions_WhenConfigured_ThenDownloadIsTheMainButton() throws {
    for state in [RouteState(), RouteState(canReplaceStop: true), RouteState(shouldAppendNewPoints: true)] {
      let data = PlacePageDataStub(objectType: .POI)
      data.stubMapNodeAttributes = MapNodeAttributesStub()
      try assertColors(makeActionBar(data: data, routeState: state), primary: .download)
    }
  }

  func test_GivenDownload_WhenCompleted_ThenPrimaryActionReturnsToRouteTo() throws {
    let data = PlacePageDataStub(objectType: .POI)
    let attributes = MapNodeAttributesStub()
    data.stubMapNodeAttributes = attributes
    let actionBar = makeActionBar(data: data)
    try assertColors(actionBar, primary: .download)

    attributes.status = .onDisk
    // The place page layouts rebuild the buttons when the download completes.
    actionBar.updateMapNodeStatus()
    XCTAssertNil(actionBar.downloadButton)
    try assertColors(actionBar, primary: .routeTo)
  }

  func test_GivenInstalledMap_WhenTerrainDownloads_ThenPrimaryActionStaysRouteTo() throws {
    let data = PlacePageDataStub(objectType: .POI)
    let attributes = MapNodeAttributesStub()
    attributes.status = .downloading
    attributes.stubMapStatus = .onDisk
    data.stubMapNodeAttributes = attributes
    let actionBar = makeActionBar(data: data)
    XCTAssertNil(actionBar.downloadButton)
    try assertColors(actionBar, primary: .routeTo)
  }

  func test_GivenMapStatusUpdateBeforeViewLoads_WhenButtonsReset_ThenUsesLatestStatusOnLoad() {
    let cases: [(MapNodeStatus, [ActionBarButtonType])] = [
      (.inQueue, [.routeTo, .bookmark, .more, .download]),
      (.onDisk, [.bookmark, .more, .routeTo]),
    ]
    for (status, expectedButtons) in cases {
      let data = PlacePageDataStub(objectType: .POI)
      let attributes = MapNodeAttributesStub()
      data.stubMapNodeAttributes = attributes
      let actionBar = makeActionBar(data: data, loadView: false)
      XCTAssertFalse(actionBar.isViewLoaded)

      attributes.status = status
      actionBar.resetButtons()
      XCTAssertFalse(actionBar.isViewLoaded)

      actionBar.loadViewIfNeeded()
      XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type }, expectedButtons)
      XCTAssertEqual(actionBar.downloadButton != nil, expectedButtons.contains(.download))
      if status == .inQueue {
        XCTAssertEqual(actionBar.downloadButton?.downloadState, .waiting)
      }
    }
  }

  func test_GivenOldHighlightPreference_WhenConfigured_ThenRouteToIsBlue() throws {
    let key = "kUDDidHighlightPoint2PointButton"
    let defaults = UserDefaults.standard
    let previous = defaults.object(forKey: key)
    defer {
      if let previous {
        defaults.set(previous, forKey: key)
      } else {
        defaults.removeObject(forKey: key)
      }
    }
    defaults.set(true, forKey: key)
    try assertColors(makeActionBar(data: PlacePageDataStub(objectType: .POI)), primary: .routeTo)
  }

  func test_GivenSavedBookmark_WhenConfigured_ThenStarIsFilled() throws {
    let data = PlacePageDataStub(objectType: .bookmark)
    data.stubBookmarkData = PlacePageBookmarkData()
    let actionBar = makeActionBar(data: data)
    try assertColors(actionBar, primary: .routeTo)
    let bookmark = try XCTUnwrap(actionBar.stackView.arrangedSubviews.compactMap { $0 as? ActionBarButton }
      .first { $0.type == .bookmark })
    XCTAssertEqual(bookmark.configuration?.image, UIImage(systemName: "star.fill"))
  }

  func test_GivenTrackRecording_WhenConfigured_ThenDeleteIconAndTitleAreRed() throws {
    try assertColors(makeActionBar(data: PlacePageDataStub(objectType: .trackRecording)), primary: .saveTrackRecording)
  }

  func test_AvoidanceActionsMatchTheWarningAndRoutingProfile() {
    let previousType = MWMRouter.type()
    defer { MWMRouter.setType(previousType) }
    let cases: [(PlacePageRoadType, ActionBarButtonType, [MWMRouterType], String)] = [
      (.steps, .avoidSteps, [.bicycle, .pedestrian], "avoid_steps"),
      (.difficultTrail, .avoidDifficultTrails, [.pedestrian], "avoid_difficult_trails"),
    ]
    for (warning, button, supported, title) in cases {
      let data = PlacePageDataStub(objectType: .POI)
      data.stubRoadType = warning
      for profile in [MWMRouterType.vehicle, .bicycle, .pedestrian, .publicTransport, .ruler] {
        MWMRouter.setType(profile)
        let actionBar = makeActionBar(data: data)
        let expected = supported.contains(profile) ? [button] : []
        XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type }, expected)
      }
      XCTAssertEqual(titleForButton(button, false), L(title))
    }
  }

  func testRelationTrackOffersNavigateWithoutDelete() throws {
    let actionBar = makeActionBar(data: PlacePageDataStub(objectType: .relationTrack))
    XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type },
                   [.routeTo, .bookmark, .more, .routeAlongTrack])
    try assertColors(actionBar, primary: .routeAlongTrack)
  }

  func testNavigateTrackIsAlwaysAvailableForTracks() throws {
    let actionBar = makeActionBar(data: PlacePageDataStub(objectType: .track))
    XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type },
                   [.routeTo, .bookmark, .more, .routeAlongTrack])
    try assertColors(actionBar, primary: .routeAlongTrack)
    let more = try XCTUnwrap(actionBar.stackView.arrangedSubviews.compactMap { $0 as? ActionBarButton }
      .first { $0.type == .more })
    XCTAssertTrue(more.showsMenuAsPrimaryAction)
    let actions = try XCTUnwrap(more.menu?.children as? [UIAction])
    XCTAssertEqual(actions.map(\.title), [titleForButton(.routeFrom, false), titleForButton(.track, false)])
    XCTAssertEqual(actions.map { $0.attributes.contains(.destructive) }, [false, true])
  }

  func testDownloadRetainsPriorityAndOverflowWhenNavigateTrackIsAvailable() throws {
    for isTrackRouting in [false, true] {
      let data = PlacePageDataStub(objectType: .track)
      data.stubMapNodeAttributes = MapNodeAttributesStub()
      let actionBar = makeActionBar(data: data)
      actionBar.isTrackRouting = isTrackRouting
      actionBar.resetButtons()
      XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type },
                     [.routeTo, .bookmark, .more, .download])
      try assertColors(actionBar, primary: .download)
      (data.stubMapNodeAttributes as? MapNodeAttributesStub)?.status = .onDisk
      actionBar.resetButtons()
      XCTAssertEqual(actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type },
                     [.routeTo, .bookmark, .more, .routeAlongTrack])
      try assertColors(actionBar, primary: .routeAlongTrack)
    }
  }

  private func assertColors(_ actionBar: ActionBarViewController, primary: ActionBarButtonType,
                            file: StaticString = #filePath, line: UInt = #line) throws {
    let actions = actionBar.stackView.arrangedSubviews.compactMap { $0 as? ActionBarButton }
    XCTAssertEqual(actions.last?.type, primary, "The main button is at the right", file: file, line: line)
    XCTAssertEqual(actions.filter(\.isPrimary).count, 1, file: file, line: line)
    for action in actions {
      let configuration = try XCTUnwrap(action.configuration, file: file, line: line)
      if action.isPrimary {
        XCTAssertEqual(configuration.baseBackgroundColor, .voltCta, file: file, line: line)
        XCTAssertEqual(configuration.baseForegroundColor, .voltOnCta, file: file, line: line)
      } else {
        XCTAssertNotEqual(configuration.baseBackgroundColor, .voltCta, "\(action.type)", file: file, line: line)
        XCTAssertEqual(configuration.baseForegroundColor == .redPrimary, action.type.isDestructive,
                       "\(action.type)", file: file, line: line)
      }
    }
  }

  private func makeActionBar(data: PlacePageDataStub, routeState: RouteState = RouteState(),
                             loadView: Bool = true) -> ActionBarViewController {
    if !StyleManager.shared.hasTheme() {
      StyleManager.shared.setTheme(MainTheme())
    }
    let actionBar = UIStoryboard.instance(.placePage).instantiateViewController(ofType: ActionBarViewController.self)
    actionBar.placePageData = data
    actionBar.canAddStop = routeState.canAddStop
    actionBar.canReplaceStop = routeState.canReplaceStop
    actionBar.shouldAppendNewPoints = routeState.shouldAppendNewPoints
    if loadView {
      actionBar.loadViewIfNeeded()
    }
    return actionBar
  }

  private func buttons(for objectType: PlacePageObjectType, _ routeState: RouteState) -> [ActionBarButtonType] {
    let actionBar = makeActionBar(data: PlacePageDataStub(objectType: objectType), routeState: routeState)
    return actionBar.stackView.arrangedSubviews.compactMap { ($0 as? ActionBarButton)?.type }
  }
}

private final class PlacePageDataStub: PlacePageData {
  var stubMapNodeAttributes: MapNodeAttributes?
  var stubBookmarkData: PlacePageBookmarkData?
  var stubRoadType: PlacePageRoadType = .none
  private let stubObjectType: PlacePageObjectType

  init(objectType: PlacePageObjectType) {
    stubObjectType = objectType
    super.init(trackInfo: TrackInfo.empty(), elevationInfo: nil)
  }

  override var mapNodeAttributes: MapNodeAttributes? { stubMapNodeAttributes }
  override var bookmarkData: PlacePageBookmarkData? { stubBookmarkData }
  override var objectType: PlacePageObjectType { stubObjectType }
  override var roadType: PlacePageRoadType { stubRoadType }
}

private final class MapNodeAttributesStub: MapNodeAttributes {
  var status: MapNodeStatus = .notDownloaded
  var stubMapStatus: MapNodeStatus?
  override var nodeStatus: MapNodeStatus { status }
  override var mapStatus: MapNodeStatus { stubMapStatus ?? status }
}
