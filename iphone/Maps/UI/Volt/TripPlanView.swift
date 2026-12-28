import SwiftUI
import VoltEvCore

/// The trip from the departure to the arrival, charge by charge, as the timeline of Android.
struct TripPlanView: View {
  @ObservedObject var charging: VoltCharging
  let garage: VoltVehicles
  @State private var opened: Set<String> = []
  @State private var replaced: Replaced?
  @State private var reportsFailed = false
  @State private var isSaying = false

  private struct Replaced: Identifiable {
    let stop: PhoneStop
    var id: String { stop.station.id }
  }

  private var plan: PhonePlan { charging.plan }

  var body: some View {
    VoltList {
      if let status = VoltTexts.status(plan) {
        HStack(spacing: 10) {
          if plan.isWorking { ProgressView() }
          Text(status).foregroundColor(plan.isWorking ? .voltSecondary : .voltWarning)
        }
      }
      if let topUp = plan.topUp, plan.offersTopUp { topUpSection(topUp) }
      if plan.state == .ready {
        Section(VoltString("volt_trip_timeline_title")) {
          departure
          ForEach(plan.stops, id: \.station.id, content: row)
          arrival
        }
        if let stay = charging.stay {
          Section(VoltString("volt_stay_title")) {
            Button(VoltTexts.stay(stay)) { isSaying = true }
              .foregroundColor(stay.asks ? .voltBrand : .voltText)
          }
        }
        if !plan.stops.isEmpty { reports }
      }
      if let note = garage.trip.flatMap({ VoltTexts.weather($0, online: garage.isWeatherOnline) }) {
        Text(note).font(.footnote).foregroundColor(.voltSecondary)
      }
    }
    .sheet(item: $replaced) { ReplaceChargerView(charging: charging, garage: garage, stop: $0.stop) }
    .sheet(isPresented: $isSaying) { stayForm }
  }

  @ViewBuilder
  private var stayForm: some View {
    if let stay = charging.stay {
      NavigationView {
        StayView(charging: charging, stay: stay) { isSaying = false }
          .navigationTitle(VoltString("volt_stay_title"))
          .navigationBarTitleDisplayMode(.inline)
          .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { isSaying = false } }
          }
      }
      .navigationViewStyle(.stack)
    }
  }

  // MARK: - Steps

  private var departure: some View {
    let level = plan.departurePercent.map { VoltString("volt_trip_start_line", $0.intValue) }
      ?? VoltString("volt_trip_departure_unknown")
    // A full battery is the driver's own answer: nothing to explain.
    return step("battery.75", level, plan.assumesFull ? nil : VoltTexts.state(garage.level))
  }

  @ViewBuilder
  private var arrival: some View {
    if let percent = plan.arrivalPercent?.intValue {
      step("flag.checkered", VoltString("volt_trip_arrival_title"), VoltString("volt_trip_arrival_soc", percent))
    }
  }

  private func step(_ symbol: String, _ title: String, _ detail: String?) -> some View {
    Label {
      VStack(alignment: .leading, spacing: 2) {
        Text(title).fontWeight(.semibold)
        if let detail {
          Text(detail).font(.subheadline).foregroundColor(.voltSecondary)
        }
      }
    } icon: {
      Image(systemName: symbol).foregroundColor(.voltBrand)
    }
    .accessibilityElement(children: .combine)
  }

  private func row(_ stop: PhoneStop) -> some View {
    DisclosureGroup(isExpanded: isOpened(stop)) {
      facts(VoltString("volt_charger_section_before"), VoltTexts.beforeGoing(stop))
      facts(VoltString("volt_charger_section_charger"), VoltTexts.facts(stop.station))
      Button(VoltString("volt_trip_stop_replace")) { replaced = Replaced(stop: stop) }
      Button(VoltString("volt_trip_stop_remove"), role: .destructive) { charging.remove(stop) }
    } label: {
      step("bolt.fill", VoltTexts.name(stop.station), "\(VoltTexts.line(stop))\n\(VoltTexts.charge(stop))")
    }
    .buttonStyle(.borderless)
  }

  private func facts(_ title: String, _ lines: [String]) -> some View {
    VStack(alignment: .leading, spacing: 2) {
      Text(title).font(.footnote.weight(.semibold))
      ForEach(lines, id: \.self) { Text($0) }
    }
    .font(.footnote)
    .foregroundColor(.voltSecondary)
  }

  private func isOpened(_ stop: PhoneStop) -> Binding<Bool> {
    let id = stop.station.id
    return Binding(get: { opened.contains(id) }, set: { if $0 { opened.insert(id) } else { opened.remove(id) } })
  }

  // MARK: - Choices

  private func topUpSection(_ topUp: PhoneTopUp) -> some View {
    Section {
      Text(VoltTexts.topUpTitle(topUp, reserve: Int(plan.reservePercent)))
      if topUp.optional {
        choice(VoltTexts.topUpSkip(topUp), isChosen: !topUp.kept) { charging.keepTopUp(false) }
        choice(VoltTexts.topUpKeep(topUp), isChosen: topUp.kept) { charging.keepTopUp(true) }
      }
    }
  }

  private func choice(_ title: String, isChosen: Bool, _ action: @escaping () -> Void) -> some View {
    Button {
      if !isChosen { action() }
    } label: {
      HStack {
        Text(title).foregroundColor(.voltText)
        Spacer()
        if isChosen { Image(systemName: "checkmark").foregroundColor(.voltBrand) }
      }
    }
    .accessibilityAddTraits(isChosen ? .isSelected : [])
  }

  private var reports: some View {
    Section {
      Button {
        reportsFailed = false
        charging.askReports { reportsFailed = !$0 }
      } label: {
        HStack {
          Text(VoltString("volt_trip_check_availability"))
          if charging.isAskingReports {
            Spacer()
            ProgressView()
          }
        }
      }
      .disabled(charging.isAskingReports)
      if reportsFailed { Text(VoltString("volt_trip_availability_failed")).foregroundColor(.voltWarning) }
    } footer: {
      Text("\(VoltString("volt_trip_prices_indicative"))\n\(VoltTexts.source(charging.sourceDate))")
    }
  }
}

/// The chargers that can take the place of a stop, best first.
struct ReplaceChargerView: View {
  let charging: VoltCharging
  let garage: VoltVehicles
  let stop: PhoneStop
  @Environment(\.dismiss) private var dismiss
  @State private var choices: [PhoneReplacement]?
  @State private var hasFailed = false

  var body: some View {
    NavigationView {
      VoltList {
        if hasFailed { Text(VoltString("volt_replace_failed")).foregroundColor(.voltWarning) }
        if let choices {
          // Without another charger, « let VoltNav choose » would only take this one off.
          if choices.isEmpty { Text(VoltString("volt_replace_none")) }
          ForEach(choices, id: \.station.id, content: row)
          if !choices.isEmpty {
            Button(VoltString("volt_replace_auto")) {
              charging.remove(stop)
              dismiss()
            }
          }
        } else {
          HStack(spacing: 10) {
            ProgressView()
            Text(VoltString("volt_replace_searching"))
          }
        }
      }
      .navigationTitle(VoltString("volt_replace_title", VoltTexts.name(stop.station)))
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) { Button(L("cancel")) { dismiss() } }
      }
    }
    .navigationViewStyle(.stack)
    .onAppear { charging.replacements(of: stop) { choices = $0 } }
  }

  private func row(_ choice: PhoneReplacement) -> some View {
    Button {
      if charging.replace(with: choice) { dismiss() } else { hasFailed = true }
    } label: {
      VStack(alignment: .leading, spacing: 2) {
        Text(VoltTexts.title(choice)).foregroundColor(.voltText)
        Text(VoltTexts.detail(choice, drivesTesla: drivesTesla)).font(.subheadline).foregroundColor(.voltSecondary)
      }
    }
  }

  private var drivesTesla: Bool { garage.activeVehicle?.name.localizedCaseInsensitiveContains("tesla") ?? false }
}
