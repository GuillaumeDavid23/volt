import SwiftUI
import VoltEvCore

/// « Trajet interrompu »: taken up again, or given up after a confirmation asked in the same sheet.
struct ResumeTripView: View {
  @ObservedObject var trip: VoltResume
  @ObservedObject var garage: VoltVehicles
  /// Still there while the sheet closes.
  let first: PhoneResumeCard
  /// The height of the content, for the sheet to take no more.
  let resized: (CGFloat) -> Void
  @State private var isGivingUp = false

  var body: some View {
    ScrollView {
      VStack(alignment: .leading, spacing: 16) {
        let card = trip.card ?? first
        if isGivingUp { confirmation(card) } else { offer(card) }
      }
      .frame(maxWidth: .infinity, alignment: .leading)
      .padding(20)
      .background(GeometryReader { content in
        Color.clear
          .onAppear { resized(content.size.height) }
          .onChange(of: content.size.height, perform: resized)
      })
    }
    .background(Color.voltSurface)
  }

  @ViewBuilder
  private func offer(_ card: PhoneResumeCard) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(VoltTexts.interrupted(card)).font(.subheadline).foregroundColor(.voltSecondary)
      Text(VoltTexts.destination(card)).font(.title2.weight(.bold)).foregroundColor(.voltText)
      if let left = VoltTexts.left(card) { Text(left).foregroundColor(.voltText) }
      if let charge = VoltTexts.charge(card) { Text(charge).font(.subheadline).foregroundColor(.voltSecondary) }
    }
    .accessibilityElement(children: .combine)
    HStack {
      if let percent = card.batteryPercent?.intValue {
        let isAbout = card.isEstimated
        Text(isAbout ? VoltString("volt_resume_battery_about", percent) : VoltTexts.percent(percent))
          .fontWeight(.semibold)
          .foregroundColor(.voltText)
          .accessibilityLabel(VoltString(isAbout ? "volt_resume_battery_about_cd" : "volt_resume_battery_cd", percent))
      }
      if let vehicle = garage.vehicles.first(where: \.active) { Text(vehicle.name).foregroundColor(.voltSecondary) }
    }
    .font(.subheadline)
    VoltMainButton(title: VoltString("volt_resume_yes")) { trip.resume() }
    second("volt_resume_new") { isGivingUp = true }
  }

  @ViewBuilder
  private func confirmation(_ card: PhoneResumeCard) -> some View {
    VStack(alignment: .leading, spacing: 4) {
      Text(VoltString("volt_resume_confirm_title", VoltTexts.destination(card)))
        .font(.title3.weight(.bold))
        .foregroundColor(.voltText)
      Text(VoltString("volt_resume_confirm_text")).foregroundColor(.voltSecondary)
    }
    .accessibilityElement(children: .combine)
    VoltMainButton(title: VoltString("volt_resume_keep")) { isGivingUp = false }
    second("volt_resume_abandon", role: .destructive) { trip.abandon() }
  }

  private func second(_ title: String, role: ButtonRole? = nil, action: @escaping () -> Void) -> some View {
    Button(role: role, action: action) {
      Text(VoltString(title)).fontWeight(.semibold).frame(maxWidth: .infinity, minHeight: 34)
    }
    .buttonStyle(.bordered)
  }
}
