protocol ActionBarViewControllerDelegate: AnyObject {
  func actionBar(_ actionBar: ActionBarViewController, didPressButton type: ActionBarButtonType)
}

final class ActionBarViewController: UIViewController {
  @IBOutlet var stackView: UIStackView!
  private(set) var downloadButton: ActionBarButton?

  var placePageData: PlacePageData!
  var isTrackRouting = false

  var canAddStop = false
  var canReplaceStop = false
  var shouldAppendNewPoints = false

  private enum Constants {
    static let tileWidth: CGFloat = 80
    static let maxTiles = 3
  }

  /// The main button is the last one, at the right.
  private var visibleButtons: [ActionBarButtonType] = []
  private var primaryButton: ActionBarButtonType?
  private var additionalButtons: [ActionBarButtonType] = []
  private var canRouteToAndFrom: Bool { !canReplaceStop && !shouldAppendNewPoints }

  weak var delegate: ActionBarViewControllerDelegate?

  override func viewDidLoad() {
    super.viewDidLoad()
    configureButtons()
  }

  // MARK: - Private methods

  private func configureButtons() {
    if placePageData.isRoutePoint, !isTrackRouting {
      visibleButtons.append(.routeRemoveStop)
    } else if placePageData.roadType != .none, !isTrackRouting {
      let options = RoutingOptions(routerType: MWMRouter.type())
      let avoidance: (RoutingAvoidance, ActionBarButtonType)
      switch placePageData.roadType {
      case .toll:
        avoidance = (.toll, .avoidToll)
      case .ferry:
        avoidance = (.ferry, .avoidFerry)
      case .dirty:
        avoidance = (.dirty, .avoidDirty)
      case .steps:
        avoidance = (.steps, .avoidSteps)
      case .difficultTrail:
        avoidance = (.difficultTrail, .avoidDifficultTrails)
      default:
        fatalError()
      }
      if options.supportedOptions.contains(avoidance.0) {
        visibleButtons.append(avoidance.1)
      }
    } else {
      configDefaultButtons()
    }

    setupButtonsState()
  }

  private func configDefaultButtons() {
    if let mapNodeAttributes = placePageData.mapNodeAttributes {
      switch mapNodeAttributes.mapStatus {
      case .onDiskOutOfDate, .onDisk, .undefined:
        break
      case .downloading, .applying, .inQueue, .error, .notDownloaded, .partly:
        visibleButtons.append(.download)
      @unknown default:
        fatalError()
      }
    }

    var buttons: [ActionBarButtonType] = []
    let routePointButton: ActionBarButtonType = canReplaceStop ? .routeReplaceStop :
      (shouldAppendNewPoints ? .routeAddDestination : .routeAddStop)
    switch placePageData.objectType {
    case .POI, .bookmark, .track, .relationTrack:
      if canReplaceStop || shouldAppendNewPoints || canAddStop {
        buttons.append(routePointButton)
      }
      if canRouteToAndFrom {
        buttons.append(.routeTo)
      }
      buttons.append(.bookmark)
      if let phones = placePageData.infoData?.phones, !phones.isEmpty {
        buttons.append(.call)
      }
      if canRouteToAndFrom {
        buttons.append(.routeFrom)
      }
      if placePageData.objectType == .track || placePageData.objectType == .relationTrack {
        buttons.append(.routeAlongTrack)
      }
      if placePageData.objectType == .track {
        buttons.append(.track)
      }
    case .trackRecording:
      buttons.append(.deleteTrackRecording)
      buttons.append(.saveTrackRecording)
    @unknown default:
      fatalError()
    }

    visibleButtons.append(contentsOf: buttons)
  }

  /// VoltNav: as on Android, one main button at the right, two or three tiles, the rest behind "More".
  private func setupButtonsState() {
    let candidates = visibleButtons
    let mainActions: [ActionBarButtonType] =
      [.download, .routeAlongTrack, .routeAddDestination, .routeReplaceStop, .routeTo, .saveTrackRecording]
    primaryButton = mainActions.first { candidates.contains($0) }
    if primaryButton == nil, candidates.count == 1 {
      primaryButton = candidates.first
    }
    var tiles = candidates.filter { $0 != primaryButton }
    // "From here" and the deletion of a track are never one tap away.
    let hidden: [ActionBarButtonType] = primaryButton == nil ? [] : tiles.filter { $0 == .routeFrom || $0 == .track }
    if !hidden.isEmpty || tiles.count > Constants.maxTiles {
      tiles.removeAll { hidden.contains($0) }
      additionalButtons = Array(tiles.dropFirst(Constants.maxTiles - 1)) + hidden
      tiles = Array(tiles.prefix(Constants.maxTiles - 1)) + [.more]
    }
    visibleButtons = tiles + (primaryButton.map { [$0] } ?? [])

    stackView.distribution = primaryButton == nil ? .fillEqually : .fill
    for buttonType in visibleButtons {
      let isPrimary = buttonType == primaryButton
      let button = ActionBarButton(type: buttonType, isSelected: isButtonSelected(buttonType), isPrimary: isPrimary)
      stackView.addArrangedSubview(button)
      if primaryButton != nil, !isPrimary {
        let width = button.widthAnchor.constraint(equalToConstant: Constants.tileWidth)
        width.priority = UILayoutPriority(999)
        width.isActive = true
      }
      if buttonType == .more {
        button.menu = moreMenu()
        button.showsMenuAsPrimaryAction = true
      } else {
        button.addAction(UIAction { [weak self] _ in
          guard let self else { return }
          delegate?.actionBar(self, didPressButton: buttonType)
        }, for: .touchUpInside)
      }
      if buttonType == .download {
        downloadButton = button
        updateDownloadButton()
      }
    }
  }

  private func isButtonSelected(_ buttonType: ActionBarButtonType) -> Bool {
    switch buttonType {
    case .bookmark:
      return placePageData.bookmarkData != nil
    case .track:
      return placePageData.trackData != nil
    default:
      return false
    }
  }

  private func moreMenu() -> UIMenu {
    UIMenu(children: additionalButtons.map { type in
      let isSelected = isButtonSelected(type)
      return UIAction(title: titleForButton(type, isSelected),
                      image: UIImage(systemName: type.symbolName(isSelected: isSelected)),
                      attributes: type.isDestructive ? .destructive : []) { [weak self] _ in
        guard let self else { return }
        delegate?.actionBar(self, didPressButton: type)
      }
    })
  }

  // MARK: - Public methods

  func resetButtons() {
    // Outlets are not connected before the view loads; viewDidLoad builds the buttons from current data.
    guard isViewLoaded else { return }
    for arrangedSubview in stackView.arrangedSubviews {
      stackView.removeArrangedSubview(arrangedSubview)
      arrangedSubview.removeFromSuperview()
    }
    visibleButtons.removeAll()
    additionalButtons.removeAll()
    primaryButton = nil
    downloadButton = nil
    configureButtons()
  }

  /// Every place page layout with this action bar has to follow the node status: the download button
  /// disappears with the map's own download, and a tap on a stale one has nothing to do.
  func updateMapNodeStatus() {
    updateDownloadButton()
    guard let mapNodeAttributes = placePageData.mapNodeAttributes else { return }
    switch mapNodeAttributes.mapStatus {
    case .onDisk, .onDiskOutOfDate, .undefined, .inQueue:
      resetButtons()
    default:
      break
    }
  }

  func updateDownloadButton() {
    guard let downloadButton = downloadButton, let mapNodeAttributes = placePageData.mapNodeAttributes else { return }
    switch mapNodeAttributes.nodeStatus {
    case .downloading:
      downloadButton.downloadState = .progress(CGFloat(mapNodeAttributes.downloadingProgress))
    case .applying, .inQueue:
      downloadButton.downloadState = .waiting
    case .error:
      downloadButton.downloadState = .failed
    case .onDisk, .undefined, .onDiskOutOfDate, .notDownloaded, .partly:
      downloadButton.downloadState = .ready
    @unknown default:
      fatalError()
    }
  }
}
