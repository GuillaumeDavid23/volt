import CarPlay

final class SettingsTemplateBuilder {
  // MARK: - CPGridTemplate builder

  class func buildGridTemplate() -> CPGridTemplate {
    let actions = SettingsTemplateBuilder.buildGridButtons()
    return CPGridTemplate(title: L("settings"),
                          gridButtons: actions)
  }

  private class func buildGridButtons() -> [CPGridButton] {
    let options = RoutingOptions(routerType: .vehicle)
    return [createUnpavedButton(options: options),
            createTollButton(options: options),
            createFerryButton(options: options)]
      + VoltAvoids.Choice.allCases.map(createAvoidButton)
      + [createEventsButton()]
  }

  // MARK: - CPGridButton builders

  /// Toggle the displayed value, but load fresh options on tap to preserve changes made on the phone.
  private class func createTollButton(options: RoutingOptions) -> CPGridButton {
    let tollIconName = options.avoidToll ? "ic_carplay_toll_active" : "ic_carplay_toll"
    let avoidToll = !options.avoidToll
    return CPGridButton(titleVariants: [L("avoid_tolls")],
                        image: UIImage(named: tollIconName)!) { _ in
      let options = RoutingOptions(routerType: .vehicle)
      options.avoidToll = avoidToll
      options.save()
      CarPlayService.shared.updateRouteAfterChangingSettings()
      CarPlayService.shared.popTemplate(animated: true)
    }
  }

  private class func createUnpavedButton(options: RoutingOptions) -> CPGridButton {
    let unpavedIconName = options.avoidDirty ? "ic_carplay_unpaved_active" : "ic_carplay_unpaved"
    let avoidDirty = !options.avoidDirty
    return CPGridButton(titleVariants: [L("avoid_unpaved")],
                        image: UIImage(named: unpavedIconName)!) { _ in
      let options = RoutingOptions(routerType: .vehicle)
      options.avoidDirty = avoidDirty
      options.save()
      CarPlayService.shared.updateRouteAfterChangingSettings()
      CarPlayService.shared.popTemplate(animated: true)
    }
  }

  private class func createFerryButton(options: RoutingOptions) -> CPGridButton {
    let ferryIconName = options.avoidFerry ? "ic_carplay_ferry_active" : "ic_carplay_ferry"
    let avoidFerry = !options.avoidFerry
    return CPGridButton(titleVariants: [L("avoid_ferry")],
                        image: UIImage(named: ferryIconName)!) { _ in
      let options = RoutingOptions(routerType: .vehicle)
      options.avoidFerry = avoidFerry
      options.save()
      CarPlayService.shared.updateRouteAfterChangingSettings()
      CarPlayService.shared.popTemplate(animated: true)
    }
  }

  /// As on Android Auto: the small roads, Paris and the big cities.
  private class func createAvoidButton(_ choice: VoltAvoids.Choice) -> CPGridButton {
    let isOn = VoltVehicles.shared.avoids.isOn(choice)
    var icon = UIImage(systemName: isOn ? choice.symbol + ".fill" : choice.symbol)!
    if isOn { icon = icon.withTintColor(.linkBlue, renderingMode: .alwaysOriginal) }
    return CPGridButton(titleVariants: [choice.title], image: icon) { _ in
      VoltVehicles.shared.avoids.set(choice, on: !isOn)
      CarPlayService.shared.updateRouteAfterChangingSettings()
      CarPlayService.shared.popTemplate(animated: true)
    }
  }

  /// The events of the road ahead, in place of the exact cameras of Organic Maps, forbidden in France.
  private class func createEventsButton() -> CPGridButton {
    CPGridButton(titleVariants: [VoltString("volt_car_events")],
                 image: UIImage(systemName: "exclamationmark.triangle.fill")!) { _ in
      CarPlayService.shared.showRoadEvents()
    }
  }
}
