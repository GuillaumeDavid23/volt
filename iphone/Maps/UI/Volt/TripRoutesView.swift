import Combine
import SwiftUI
import VoltEvCore

/// The way to the comparison of the routes, under the energy of the one shown, or why there is none.
final class TripRoutesView: TripAdviceView {
  private var subscription: AnyCancellable?

  init(routes: VoltRoutes = VoltVehicles.shared.routes) {
    super.init(identifier: "tripRoutes")
    subscription = routes.$shown.sink { [weak self] shown in
      guard let self else { return }
      let compare = shown.routes.isEmpty ? [] :
        [Choice(title: VoltString("volt_drive_routes_compare", shown.routes.count)) { VoltScreens.openRoutes() }]
      let alone: String? = if !shown.routes.isEmpty {
        nil
      } else if shown.isSearching {
        VoltString("volt_drive_routes_searching")
      } else if shown.foundNone {
        VoltString(Self.avoidsRoads ? "volt_drive_routes_none_options" : "volt_drive_routes_none")
      } else {
        nil
      }
      show(nil, status: shown.isChoiceRefused ? VoltString("volt_car_prep_not_kept") : alone,
           tone: shown.isChoiceRefused ? .warning : shown.isSearching ? .working : .plain, choices: compare)
    }
  }

  private static var avoidsRoads: Bool {
    let options = RoutingOptions(routerType: .vehicle)
    return options.avoidToll || options.avoidMotorway || options.avoidFerry || options.avoidDirty
      || VoltVehicles.shared.avoids.count > 0
  }

  @available(*, unavailable)
  required init(coder _: NSCoder) {
    fatalError("init(coder:) has not been implemented")
  }
}

/// Every route proposed for the trip, its charges counted, against the one shown.
struct RouteChoicesView: View {
  @ObservedObject var routes: VoltRoutes
  let choose: (PhoneRoute) -> Void

  var body: some View {
    let shown = routes.shown.routes.first { $0.isShown }
    VoltList {
      ForEach(routes.shown.routes, id: \.id) { route in
        Button { if !route.isShown { choose(route) } } label: { card(route, against: shown?.letter) }
          .accessibilityElement(children: .combine)
          .accessibilityAddTraits(route.isShown ? .isSelected : [])
      }
    }
  }

  private func card(_ route: PhoneRoute, against letter: String?) -> some View {
    HStack(alignment: .top, spacing: 12) {
      Text(route.letter)
        .font(.headline)
        .foregroundColor(route.isShown ? .white : .voltBrand)
        .frame(width: 30, height: 30)
        .background(Circle().fill(route.isShown ? Color.voltBrand : .voltBackground))
      VStack(alignment: .leading, spacing: 4) {
        HStack(alignment: .firstTextBaseline) {
          Text(VoltTexts.title(route)).font(.subheadline.weight(.semibold)).foregroundColor(.voltBrand)
          Spacer()
          Text(VoltTexts.duration(route.totalS)).font(.headline).foregroundColor(.voltText)
        }
        if let way = VoltTexts.way(route) { Text(way).foregroundColor(.voltText) }
        Text(VoltTexts.arrival(route)).foregroundColor(route.energy == .kept ? .voltText : .voltWarning)
        Text(VoltTexts.facts(route)).foregroundColor(.voltSecondary)
        if let energy = VoltTexts.energy(route) { Text(energy).foregroundColor(.voltWarning) }
        let changes = VoltTexts.changes(route)
        if let letter, !changes.isEmpty {
          Text(VoltString("volt_a451_vs", letter)).font(.footnote).foregroundColor(.voltSecondary)
          changes.dropFirst().reduce(text(changes[0])) { $0 + Text(" · ").foregroundColor(.voltSecondary) + text($1) }
        }
      }
      .font(.subheadline)
      .multilineTextAlignment(.leading)
    }
    .padding(.vertical, 4)
  }

  private func text(_ change: VoltTexts.RouteChange) -> Text {
    let color: Color = change.isGain.map { $0 ? Color(UIColor.voltSuccess) : .voltWarning } ?? .voltSecondary
    return Text(change.text).fontWeight(.semibold).foregroundColor(color)
  }
}
