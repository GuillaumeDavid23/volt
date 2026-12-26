import CarPlay
import VoltEvCore

/// The choice of the route in the car, before the guidance.
enum CarPlayRoutes {
  /// Beside the preview of the route. Nil without a choice.
  static func button(_ shown: VoltRoutes.Shown, action: @escaping () -> Void) -> CPBarButton? {
    guard shown.routes.count > 1 else { return nil }
    return CPBarButton(title: VoltString("volt_carplay_routes", shown.routes.count)) { _ in action() }
  }

  static func template(_ shown: VoltRoutes.Shown, onChosen: @escaping (PhoneRoute) -> Void) -> CPListTemplate {
    let rows = shown.routes.map { route in
      let mark = route.isShown ? "✓ " : ""
      // The car keeps two lines: what sets the route apart, then why to take it or not.
      let row = CPListItem(text: mark + VoltTexts.join([VoltTexts.duration(route.totalS), VoltTexts.title(route)]),
                           detailText: VoltTexts.join([VoltTexts.energy(route), VoltTexts.way(route), VoltTexts.facts(route)]))
      row.handler = { _, completion in
        completion()
        onChosen(route)
      }
      return row
    }
    let note = shown.isChoiceRefused ? VoltString("volt_car_prep_not_kept") : nil
    return CPListTemplate(title: VoltString("volt_trip_routes_title"),
                          sections: [CPListSection(items: rows, header: note, sectionIndexTitle: nil)])
  }
}
