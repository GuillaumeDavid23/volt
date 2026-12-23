enum ActionBarButtonType {
  case bookmark
  case track
  case saveTrackRecording
  case deleteTrackRecording
  case call
  case download
  case more
  case routeAddStop
  case routeReplaceStop
  case routeFrom
  case routeRemoveStop
  case routeTo
  case routeAlongTrack
  case avoidToll
  case avoidDirty
  case avoidFerry
  case avoidSteps
  case avoidDifficultTrails
  case routeAddDestination

  /// Red, and never the main button.
  var isDestructive: Bool {
    self == .track || self == .deleteTrackRecording || self == .routeRemoveStop
  }

  func symbolName(isSelected: Bool) -> String {
    switch self {
    case .bookmark: isSelected ? "star.fill" : "star"
    case .track, .deleteTrackRecording: "trash"
    case .saveTrackRecording: "checkmark"
    case .call: "phone.fill"
    case .download: "arrow.down.circle"
    case .more: "ellipsis"
    case .routeAddStop, .routeAddDestination: "plus.circle"
    case .routeReplaceStop: "arrow.triangle.2.circlepath"
    case .routeFrom: "mappin.and.ellipse"
    case .routeRemoveStop: "minus.circle"
    case .routeTo, .routeAlongTrack: "arrow.triangle.turn.up.right.diamond.fill"
    case .avoidToll, .avoidDirty, .avoidFerry, .avoidSteps, .avoidDifficultTrails: "nosign"
    }
  }
}

func titleForButton(_ type: ActionBarButtonType, _ isSelected: Bool) -> String {
  switch type {
  case .download: return L("download")
  case .call: return L("placepage_call_button")
  case .bookmark:
    if isSelected { return L("delete") }
    return L(BookmarksManager.shared().hasRecentlyDeletedBookmark() ? "restore" : "save")
  case .track, .deleteTrackRecording: return L("delete")
  case .saveTrackRecording: return L("save")
  case .routeFrom: return L("p2p_from_here")
  case .routeTo: return VoltString("volt_place_route_short")
  case .routeAlongTrack: return L("navigate_track")
  case .more: return L("placepage_more_button")
  case .routeAddStop: return L("placepage_add_stop")
  case .routeAddDestination: return L("route_add_destination")
  case .routeReplaceStop: return L("placepage_replace_stop")
  case .routeRemoveStop: return L("placepage_remove_stop")
  case .avoidToll: return L("avoid_tolls")
  case .avoidDirty: return L("avoid_unpaved")
  case .avoidFerry: return L("avoid_ferry")
  case .avoidSteps: return L("avoid_steps")
  case .avoidDifficultTrails: return L("avoid_difficult_trails")
  }
}

/// Buttons of the VoltNav bars: tiles with an icon above its label, and one main button.
extension UIButton.Configuration {
  static func voltTile(title: String, symbolName: String, color: UIColor = .blackPrimaryText) -> UIButton.Configuration {
    var configuration = UIButton.Configuration.filled()
    configuration.image = UIImage(systemName: symbolName)
    configuration.preferredSymbolConfigurationForImage = UIImage.SymbolConfiguration(pointSize: 18, weight: .medium)
    configuration.imagePlacement = .top
    configuration.imagePadding = 4
    configuration.contentInsets = NSDirectionalEdgeInsets(top: 4, leading: 2, bottom: 4, trailing: 2)
    configuration.background.cornerRadius = 12
    configuration.baseBackgroundColor = .pressBackground
    configuration.baseForegroundColor = color
    configuration.titleLineBreakMode = .byTruncatingTail
    configuration.attributedTitle = AttributedString(title, attributes: AttributeContainer([
      .font: UIFont.systemFont(ofSize: 11, weight: .medium).dynamic(maxSize: 14),
    ]))
    return configuration
  }

  static func voltMain(title: String, symbolName: String?,
                       background: UIColor = .voltCta, color: UIColor = .voltOnCta) -> UIButton.Configuration {
    var configuration = UIButton.Configuration.filled()
    configuration.image = symbolName.flatMap { UIImage(systemName: $0) }
    configuration.imagePadding = 8
    configuration.contentInsets = NSDirectionalEdgeInsets(top: 4, leading: 12, bottom: 4, trailing: 12)
    configuration.background.cornerRadius = 12
    configuration.baseBackgroundColor = background
    configuration.baseForegroundColor = color
    configuration.titleLineBreakMode = .byWordWrapping
    configuration.titleAlignment = .center
    configuration.attributedTitle = AttributedString(title, attributes: AttributeContainer([
      .font: UIFont.semibold17.dynamic(maxSize: 22),
    ]))
    return configuration
  }
}

final class ActionBarButton: UIButton {
  enum DownloadState: Equatable {
    case ready
    case waiting
    case progress(CGFloat)
    case failed
  }

  private enum Constants {
    /// A longer label takes the room of the icon.
    static let maxTitleLengthWithIcon = 14
  }

  let type: ActionBarButtonType
  let isPrimary: Bool

  var downloadState: DownloadState = .ready {
    didSet {
      if downloadState != oldValue { updateDownloadState() }
    }
  }

  init(type: ActionBarButtonType, isSelected: Bool, isPrimary: Bool) {
    self.type = type
    self.isPrimary = isPrimary
    super.init(frame: .zero)
    let title = titleForButton(type, isSelected)
    let symbolName = type.symbolName(isSelected: isSelected)
    if isPrimary {
      configuration = .voltMain(title: title,
                                symbolName: title.count > Constants.maxTitleLengthWithIcon ? nil : symbolName,
                                background: type.isDestructive ? .pressBackground : .voltCta,
                                color: type.isDestructive ? .redPrimary : .voltOnCta)
    } else {
      let color: UIColor = type.isDestructive ? .redPrimary : (isSelected ? .linkBlue : .blackPrimaryText)
      configuration = .voltTile(title: title, symbolName: symbolName, color: color)
    }
    showsLargeContentViewer = true
    largeContentTitle = title
    largeContentImage = UIImage(systemName: symbolName)
    addInteraction(UILargeContentViewerInteraction())
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  private func updateDownloadState() {
    let title: String
    let symbolName: String
    switch downloadState {
    case .ready:
      title = titleForButton(.download, false)
      symbolName = ActionBarButtonType.download.symbolName(isSelected: false)
    case .waiting:
      title = L("downloading")
      symbolName = "xmark"
    case .progress(let progress):
      title = NumberFormatter.localizedString(from: NSNumber(value: Double(progress)), number: .percent)
      symbolName = "xmark"
    case .failed:
      title = L("downloader_retry")
      symbolName = "arrow.clockwise"
    }
    configuration = .voltMain(title: title, symbolName: symbolName)
    configuration?.showsActivityIndicator = downloadState == .waiting
    largeContentTitle = title
  }
}
