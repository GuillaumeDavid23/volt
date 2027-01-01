import CarPlay
import VoltEvCore

/// The shortcuts of the car above the recent searches: Home and Work once they are set, then the nearest charger or
/// fuel station.
enum CarPlayPlaces {
  static func shortcuts(garage: VoltVehicles, here: CLLocation?, onPlace: @escaping (PhonePlace) -> Void,
                        onNearest: @escaping (PhoneNearestKind) -> Void) -> CPListSection {
    let places = VoltPlaces.kinds.compactMap { kind in
      garage.places[kind].map { place in
        item(VoltTexts.title(kind), VoltTexts.detail(place, from: here), kind.symbol) { onPlace(place) }
      }
    }
    let nearest = garage.nearest.kinds.map { kind in
      item(VoltTexts.title(kind), VoltString("volt_nearest_chip_hint"), kind.symbol) { onNearest(kind) }
    }
    return CPListSection(items: places + nearest)
  }

  static func nearestTemplate(_ stops: [PhoneNear], kind: PhoneNearestKind, staleMinutes: Int?,
                              onChosen: @escaping (PhoneNear) -> Void) -> CPListTemplate {
    let items = stops.prefix(Int(PhoneNearest.companion.FIRST)).map { stop in
      // A row has two lines: the warning comes before the rest, which may be cut.
      item(VoltTexts.name(stop), VoltTexts.join([VoltTexts.warning(stop).map { "⚠ \($0)" }, VoltTexts.detail(stop)]),
           kind.symbol) { onChosen(stop) }
    }
    let note = VoltTexts.note(kind, staleMinutes: staleMinutes)?.replacingOccurrences(of: "\n", with: " · ")
    return CPListTemplate(title: VoltTexts.count(items.count, kind),
                          sections: [CPListSection(items: items, header: note, sectionIndexTitle: nil)])
  }

  private static func item(_ title: String, _ detail: String, _ symbol: String,
                           action: @escaping () -> Void) -> CPListItem {
    let item = CPListItem(text: title, detailText: detail, image: UIImage(systemName: symbol))
    item.handler = { _, completion in
      completion()
      action()
    }
    return item
  }
}
