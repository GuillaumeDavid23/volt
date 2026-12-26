/// VoltNav: bottom panel of the guidance, as on Android: arrival, time and distance left, then the commands.
final class NavigationControlView: SolidTouchView {
  private enum Constants {
    static let maxWidth: CGFloat = 560
    static let cornerRadius: CGFloat = 20
    static let margin: CGFloat = 16
    static let tileHeight: CGFloat = 64
    static let foldDelay: TimeInterval = 8
  }

  private let backgroundView = UIView()
  private let headerView = UIView()
  private let arrivalLabel = UILabel()
  private let remainingLabel = UILabel()
  private let energyLabel = UILabel()
  private let zoneLabel = UILabel()
  private let roadLabel = UILabel()
  private let chargeButton = UIButton(configuration: .tinted())
  private lazy var notes = UIStackView(arrangedSubviews: [energyLabel, zoneLabel, roadLabel, chargeButton,
                                                          proposalView])
  /// The charge proposed when the battery falls short.
  private let proposalView = TripAdviceView(identifier: "guidanceProposal")
  private var proposalShown: [String]?
  private let moreButton = UIButton(type: .system)
  private let progressView = UIProgressView(progressViewStyle: .bar)
  private let commandsView = UIStackView()
  private let voiceButton = UIButton()
  private let trackRecordingButton = UIButton()
  /// For the testers only.
  private let markButton = UIButton()
  private let stopButton = UIButton()

  private lazy var dimBackground: DimBackground = .init(mainView: self, tapAction: { [weak self] in
    self?.fold()
  })

  weak var ownerView: UIView!
  weak var delegate: RouteNavigationControlsDelegate!

  private var extendedConstraint: NSLayoutConstraint!
  private var notExtendedConstraint: NSLayoutConstraint!
  private var commandsBottomConstraint: NSLayoutConstraint!
  private var trackRecordingState: TrackRecordingState?
  private var foldTimer: Timer?
  private var viewportBottom: CGFloat = 0

  var isVisible = false {
    didSet {
      guard isVisible != oldValue else { return }
      if isVisible {
        addView()
      } else {
        removeView()
      }
    }
  }

  private var isExtended = false {
    didSet {
      guard isVisible, let superview, isExtended != oldValue else { return }
      dimBackground.setVisible(isExtended, completion: nil)
      updateMoreButton()
      commandsView.isHidden = !isExtended
      superview.animateConstraints(animations: { [weak self] in
        guard let self else { return }
        if isExtended {
          notExtendedConstraint.isActive = false
          extendedConstraint.isActive = true
        } else {
          extendedConstraint.isActive = false
          notExtendedConstraint.isActive = true
        }
      })
    }
  }

  init() {
    super.init(frame: .zero)
    setupView()
    layout()
    MWMTextToSpeech.add(self)
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }

  deinit {
    foldTimer?.invalidate()
  }

  // MARK: - Setup

  private func setupView() {
    translatesAutoresizingMaskIntoConstraints = false
    maximumContentSizeCategory = .accessibilityMedium

    backgroundView.backgroundColor = .whitePrimary
    backgroundView.layer.cornerRadius = Constants.cornerRadius
    backgroundView.layer.cornerCurve = .continuous
    backgroundView.layer.maskedCorners = [.layerMinXMinYCorner, .layerMaxXMinYCorner]
    backgroundView.layer.shadowColor = UIColor.black.cgColor
    backgroundView.layer.shadowOpacity = 0.2
    backgroundView.layer.shadowRadius = 6

    headerView.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(toggleCommands)))
    let swipes: [(UISwipeGestureRecognizer.Direction, Selector)] = [(.up, #selector(unfold)), (.down, #selector(fold))]
    for (direction, action) in swipes {
      let swipe = UISwipeGestureRecognizer(target: self, action: action)
      swipe.direction = direction
      addGestureRecognizer(swipe)
    }

    arrivalLabel.font = UIFont.monospacedDigitSystemFont(ofSize: 32, weight: .bold).dynamic
    arrivalLabel.textColor = .voltEta
    remainingLabel.font = UIFont.monospacedDigitSystemFont(ofSize: 17, weight: .semibold).dynamic
    remainingLabel.textColor = .blackPrimaryText
    for label in [arrivalLabel, remainingLabel] {
      label.adjustsFontForContentSizeCategory = true
      label.configureSingleLineAutoScaling()
    }
    notes.axis = .vertical
    for (label, identifier) in [(energyLabel, "guidanceEnergy"), (zoneLabel, "guidanceZone"), (roadLabel, "guidanceRoad")] {
      label.font = UIFont.preferredFont(forTextStyle: .subheadline)
      label.adjustsFontForContentSizeCategory = true
      label.numberOfLines = 0
      label.accessibilityIdentifier = identifier
    }
    notes.setCustomSpacing(8, after: roadLabel)
    notes.setCustomSpacing(8, after: chargeButton)
    chargeButton.configuration?.image = UIImage(systemName: "bolt.fill")
    chargeButton.configuration?.imagePadding = 8
    chargeButton.configuration?.baseForegroundColor = .linkBlue
    chargeButton.configuration?.baseBackgroundColor = .linkBlue
    chargeButton.accessibilityIdentifier = "guidanceCharge"
    chargeButton.isHidden = true
    addAction(to: chargeButton) { _ in VoltScreens.openCharge() }
    zoneLabel.textColor = .voltWarning
    roadLabel.textColor = .blackSecondaryText
    arrivalLabel.setContentCompressionResistancePriority(.required, for: .horizontal)
    arrivalLabel.setContentHuggingPriority(.required, for: .horizontal)

    var more = UIButton.Configuration.filled()
    more.cornerStyle = .capsule
    more.baseBackgroundColor = .pressBackground
    more.baseForegroundColor = .blackPrimaryText
    moreButton.configuration = more
    moreButton.accessibilityLabel = VoltString("volt_nav_cmd_more")
    moreButton.addTarget(self, action: #selector(toggleCommands), for: .touchUpInside)
    updateMoreButton()

    progressView.progressTintColor = .linkBlue
    progressView.trackTintColor = .blackDividers

    commandsView.axis = .vertical
    commandsView.spacing = 8
    commandsView.isHidden = true
    let search = commandButton(title: L("search"), symbolName: "magnifyingglass") { _ in
      MapViewController.shared()?.searchManager.startSearching(isRouting: true)
    }
    let places = commandButton(title: VoltString("volt_my_places"), symbolName: "star") { _ in
      MapViewController.shared()?.bookmarksCoordinator.open()
    }
    let voiceSettings = commandButton(title: VoltString("volt_nav_cmd_voice_settings"), symbolName: "waveform") { view in
      view.openVoiceSettings()
    }
    let settings = commandButton(title: VoltString("volt_nav_cmd_settings"), symbolName: "gearshape") { view in
      view.delegate.settingsButtonDidTap()
    }
    addAction(to: voiceButton) { view in
      if MWMTextToSpeech.isTTSEnabled() {
        view.delegate.ttsButtonDidTap()
      } else {
        view.openVoiceSettings()
      }
    }
    addAction(to: trackRecordingButton) { $0.delegate.trackRecordingButtonDidTap() }
    for tiles in [[search, places, voiceButton], [voiceSettings, trackRecordingButton, settings]] {
      let row = UIStackView(arrangedSubviews: tiles)
      row.spacing = 8
      row.distribution = .fillEqually
      row.heightAnchor.constraint(equalToConstant: Constants.tileHeight).isActive = true
      commandsView.addArrangedSubview(row)
    }

    stopButton.configuration = .voltMain(title: L("navigation_stop_button"), symbolName: "xmark",
                                         background: .buttonRed, color: .white)
    stopButton.heightAnchor.constraint(equalToConstant: 52).isActive = true
    stopButton.addTarget(self, action: #selector(confirmStop), for: .touchUpInside)
    markButton.configuration = .voltTile(title: VoltString("volt_testers_mark"), symbolName: "flag",
                                         color: .blackPrimaryText)
    markButton.heightAnchor.constraint(equalToConstant: Constants.tileHeight).isActive = true
    addAction(to: markButton) { _ in VoltScreens.markMoment() }
    commandsView.addArrangedSubview(markButton)
    commandsView.addArrangedSubview(stopButton)

    updateVoiceButton()
    setTrackRecordingState(.inactive)
  }

  private func commandButton(title: String, symbolName: String,
                             action: @escaping (NavigationControlView) -> Void) -> UIButton {
    let button = UIButton(configuration: .voltTile(title: title, symbolName: symbolName))
    addAction(to: button) { view in
      view.fold()
      action(view)
    }
    return button
  }

  private func addAction(to button: UIButton, _ action: @escaping (NavigationControlView) -> Void) {
    button.addAction(UIAction { [weak self] _ in
      guard let self else { return }
      restartFoldTimer()
      action(self)
    }, for: .touchUpInside)
  }

  private func layout() {
    [backgroundView, headerView, progressView, commandsView].forEach(addSubview)
    [arrivalLabel, remainingLabel, notes, moreButton].forEach(headerView.addSubview)
    [backgroundView, headerView, progressView, commandsView, arrivalLabel, remainingLabel, notes,
     moreButton]
      .forEach { $0.translatesAutoresizingMaskIntoConstraints = false }

    let width = headerView.widthAnchor.constraint(equalTo: widthAnchor, constant: -2 * Constants.margin)
    width.priority = .defaultHigh
    commandsBottomConstraint = commandsView.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -Constants.margin)
    NSLayoutConstraint.activate([
      // The panel stays in the safe area at the sides, its background does not.
      backgroundView.topAnchor.constraint(equalTo: topAnchor),
      backgroundView.bottomAnchor.constraint(equalTo: bottomAnchor),
      backgroundView.leadingAnchor.constraint(equalTo: leadingAnchor, constant: -100),
      backgroundView.trailingAnchor.constraint(equalTo: trailingAnchor, constant: 100),

      headerView.topAnchor.constraint(equalTo: topAnchor),
      headerView.centerXAnchor.constraint(equalTo: centerXAnchor),
      headerView.widthAnchor.constraint(lessThanOrEqualToConstant: Constants.maxWidth),
      width,

      arrivalLabel.leadingAnchor.constraint(equalTo: headerView.leadingAnchor),
      arrivalLabel.topAnchor.constraint(equalTo: headerView.topAnchor, constant: 14),
      notes.topAnchor.constraint(equalTo: arrivalLabel.bottomAnchor),
      notes.leadingAnchor.constraint(equalTo: headerView.leadingAnchor),
      notes.trailingAnchor.constraint(equalTo: headerView.trailingAnchor),
      notes.bottomAnchor.constraint(equalTo: headerView.bottomAnchor, constant: -10),
      remainingLabel.leadingAnchor.constraint(equalTo: arrivalLabel.trailingAnchor, constant: 16),
      remainingLabel.centerYAnchor.constraint(equalTo: arrivalLabel.centerYAnchor),
      moreButton.leadingAnchor.constraint(greaterThanOrEqualTo: remainingLabel.trailingAnchor, constant: 8),
      moreButton.trailingAnchor.constraint(equalTo: headerView.trailingAnchor),
      moreButton.centerYAnchor.constraint(equalTo: arrivalLabel.centerYAnchor),
      moreButton.widthAnchor.constraint(equalToConstant: 44),
      moreButton.heightAnchor.constraint(equalToConstant: 44),

      progressView.topAnchor.constraint(equalTo: headerView.bottomAnchor),
      progressView.leadingAnchor.constraint(equalTo: headerView.leadingAnchor),
      progressView.trailingAnchor.constraint(equalTo: headerView.trailingAnchor),
      progressView.heightAnchor.constraint(equalToConstant: 4),

      commandsView.topAnchor.constraint(equalTo: progressView.bottomAnchor, constant: Constants.margin),
      commandsView.leadingAnchor.constraint(equalTo: headerView.leadingAnchor),
      commandsView.trailingAnchor.constraint(equalTo: headerView.trailingAnchor),
      commandsBottomConstraint,
    ])
  }

  override func layoutSubviews() {
    super.layoutSubviews()
    guard isVisible, superview != nil else { return }
    commandsBottomConstraint.constant = -max(ownerView.safeAreaInsets.bottom, Constants.margin)
    updateVisibleViewportArea()
  }

  private func addView() {
    guard superview != ownerView else { return }
    ownerView.addSubview(self)

    let guide = ownerView.safeAreaLayoutGuide
    leadingAnchor.constraint(equalTo: guide.leadingAnchor).isActive = true
    trailingAnchor.constraint(equalTo: guide.trailingAnchor).isActive = true
    extendedConstraint = bottomAnchor.constraint(equalTo: ownerView.bottomAnchor)
    notExtendedConstraint = progressView.bottomAnchor.constraint(equalTo: guide.bottomAnchor, constant: -4)
    notExtendedConstraint.isActive = true

    updateVoiceButton()
    let testers = VoltVehicles.shared.testers.core
    markButton.isHidden = !testers.isTester || testers.suspension != nil
#if DEBUG
    if ProcessInfo.processInfo.environment["VOLT_GUIDE_COMMANDS"] != nil { unfold() }
#endif
  }

  private func removeView() {
    foldTimer?.invalidate()
    // The next guidance starts folded.
    isExtended = false
    commandsView.isHidden = true
    updateMoreButton()
    updateVisibleViewportArea(onClose: true)
    dimBackground.setVisible(false, completion: {
      self.removeFromSuperview()
    })
  }

  private func updateVisibleViewportArea(onClose: Bool = false) {
    let bottom = onClose ? 0 : progressView.frame.maxY + ownerView.safeAreaInsets.bottom
    guard bottom != viewportBottom else { return }
    viewportBottom = bottom
    MapViewController.shared()?.updateVisibleAreaInsets(for: self,
                                                        insets: UIEdgeInsets(top: 0, left: 0, bottom: bottom, right: 0),
                                                        updatingViewport: true)
  }

  // MARK: - State

  func setTrackRecordingState(_ state: TrackRecordingState) {
    guard state != trackRecordingState else { return }
    trackRecordingState = state
    let isActive = state == .active
    trackRecordingButton.configuration = .voltTile(title: L(isActive ? "stop_track_recording" : "start_track_recording"),
                                                   symbolName: isActive ? "stop.circle" : "record.circle",
                                                   color: isActive ? .redPrimary : .blackPrimaryText)
  }

  func onNavigationInfoUpdated(_ info: MWMNavigationDashboardEntity) {
    guard isVisible else { return }
    arrivalLabel.text = info.arrival
    let distance = [info.targetDistance, info.targetUnits].compactMap { $0 }.joined(separator: "\u{00A0}")
    remainingLabel.text = [DurationFormatter.routingDurationString(from: TimeInterval(info.timeToTarget)), distance]
      .filter { !$0.isEmpty }
      .joined(separator: " · ")
    progressView.progress = Float(info.progress / 100)
    let arrival = VoltVehicles.shared.arrival
    energyLabel.text = arrival.map(VoltTexts.arrival)
    energyLabel.textColor = arrival?.kind.voltColor
    zoneLabel.text = VoltTexts.zone(VoltVehicles.shared.driving.assist.zoneLeftM?.doubleValue)
    roadLabel.text = VoltVehicles.shared.traffic.guidance
    let charge = VoltVehicles.shared.charge
    let line = charge.isRunning ? VoltString("volt_prep_charging") : charge.offer.map(VoltTexts.offer)
    if chargeButton.configuration?.title != line { chargeButton.configuration?.title = line }
    if chargeButton.isHidden != (line == nil) { chargeButton.isHidden = line == nil }
    updateProposal()
  }

  /// Only when its words change: a button must not go away under a finger.
  private func updateProposal() {
    let enRoute = VoltVehicles.shared.enRoute
    let proposal = enRoute.proposal
    let words = proposal.map { [VoltTexts.title($0), VoltTexts.detail($0), $0.station?.id ?? ""] }
    guard words != proposalShown else { return }
    proposalShown = words
    guard let proposal, let words else { return proposalView.show(nil, status: nil, tone: .plain, choices: []) }
    let add = TripAdviceView.Choice(title: VoltString("volt_a6_add_stop"), isMain: true) { [weak self] in
      enRoute.add(proposal)
      self?.updateProposal()
    }
    let goOn = TripAdviceView.Choice(title: VoltString("volt_a6_go_on")) { [weak self] in
      enRoute.goOn()
      self?.updateProposal()
    }
    proposalView.show(words[0], status: words[1], tone: proposal.isRisk ? .warning : .plain,
                      choices: proposal.station == nil ? [goOn] : [add, goOn])
  }

  private func updateVoiceButton() {
    let isOn = MWMTextToSpeech.isTTSEnabled() && MWMTextToSpeech.tts().active
    voiceButton.configuration = .voltTile(title: VoltString("volt_nav_cmd_voice"),
                                          symbolName: isOn ? "speaker.wave.2.fill" : "speaker.slash.fill",
                                          color: isOn ? .linkBlue : .blackPrimaryText)
    voiceButton.accessibilityValue = L(isOn ? "on" : "off")
  }

  private func updateMoreButton() {
    moreButton.configuration?.image = UIImage(systemName: isExtended ? "chevron.down" : "chevron.up",
                                              withConfiguration: UIImage.SymbolConfiguration(weight: .semibold))
  }

  // MARK: - Actions

  @objc private func toggleCommands() {
    if isExtended {
      fold()
    } else {
      unfold()
    }
  }

  @objc private func unfold() {
    isExtended = true
    restartFoldTimer()
  }

  @objc private func fold() {
    foldTimer?.invalidate()
    isExtended = false
  }

  private func restartFoldTimer() {
    foldTimer?.invalidate()
    guard isExtended else { return }
#if DEBUG
    if ProcessInfo.processInfo.environment["VOLT_GUIDE_COMMANDS"] != nil { return }
#endif
    foldTimer = Timer.scheduledTimer(withTimeInterval: Constants.foldDelay, repeats: false) { [weak self] _ in
      self?.fold()
    }
  }

  private func openVoiceSettings() {
    fold()
    MapViewController.shared()?.navigationController?
      .pushViewController(SettingsBuilder.build(.voiceInstructions), animated: true)
  }

  /// As on Android, one tap never ends the guidance.
  @objc private func confirmStop() {
    foldTimer?.invalidate()
    let alert = UIAlertController(title: VoltString("volt_nav_back_title"), message: nil, preferredStyle: .actionSheet)
    // Only a trip without steps: the ones already passed are not told apart here.
    if let finish = MWMRouter.finishPoint(), MWMRouter.pointsCount() == 2, !MWMRouter.hasTrackNavigationSession() {
      alert.addAction(UIAlertAction(title: VoltString("volt_nav_back_keep"), style: .default) { [weak self] _ in
        self?.delegate.stopRoutingButtonDidTap()
        DispatchQueue.main.async { MWMRouter.build(to: finish, bestRouter: false) }
      })
    }
    alert.addAction(UIAlertAction(title: VoltString("volt_nav_back_stop"), style: .destructive) { [weak self] _ in
      self?.delegate.stopRoutingButtonDidTap()
    })
    alert.addAction(UIAlertAction(title: VoltString("volt_nav_back_continue"), style: .cancel) { [weak self] _ in
      self?.fold()
    })
    alert.popoverPresentationController?.sourceView = stopButton
    alert.popoverPresentationController?.sourceRect = stopButton.bounds
    MapViewController.shared()?.present(alert, animated: true)
  }

  // MARK: - Areas

  override var sideButtonsAreaAffectDirections: MWMAvailableAreaAffectDirections {
    .bottom
  }

  override var widgetsAreaAffectDirections: MWMAvailableAreaAffectDirections {
    alternative(iPhone: .bottom, iPad: [])
  }

  override var trackRecordingButtonAreaAffectDirections: MWMAvailableAreaAffectDirections {
    .bottom
  }
}

extension NavigationControlView: MWMTextToSpeechObserver {
  func onTTSStatusUpdated() {
    updateVoiceButton()
  }
}
