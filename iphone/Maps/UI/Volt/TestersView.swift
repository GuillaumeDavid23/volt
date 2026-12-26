import SwiftUI
import VoltEvCore

/// The private tester programme: joining with an invitation, then the tester's own space. VoltTesterActivity of
/// Android, without what is shared: the iPhone sends no measurement.
struct TestersView: View {
  @ObservedObject var testers: VoltTesters
  let reports: PhoneTesterReports
  @State private var isJoining: Bool
  @State private var code = ""
  @State private var codeError = false
  @State private var name = ""
  @State private var nameAnswer: String?
  @State private var email = ""
  @State private var isOldEnough = false
  @State private var error: String?
  @State private var isBusy = false
  @State private var sent: [PhoneSentReport]?
  @State private var hasAsked = false

  private var core: PhoneTesters { testers.core }

  init(testers: VoltTesters, reports: PhoneTesterReports) {
    self.testers = testers
    self.reports = reports
    _isJoining = State(initialValue: Self.mustJoin(testers.core))
  }

  private static func mustJoin(_ core: PhoneTesters) -> Bool {
    if core.isLeaving || core.hasEnded || core.suspension != nil { return false }
    return !core.isTester || core.isNameless
  }

  var body: some View {
    VoltList {
      if let given = testers.recoveryCode {
        RecoveryCodeView(code: given) {
          testers.recoveryCode = nil
          entered()
        }
      } else {
        if core.hasOldRequest { oldRequest }
        if isJoining { join } else { home }
      }
    }
    .onAppear(perform: refresh)
    .alert(VoltString("volt_testers_transfer"), isPresented: .constant(testers.transferCode != nil)) {
      Button(L("ok")) { testers.transferCode = nil }
    } message: {
      Text(VoltString("volt_testers_transfer_code", testers.transferCode ?? ""))
    }
    .accessibilityIdentifier("testers")
  }

  /// Asked with an earlier access: a new one neither carries it on nor cancels it.
  private var oldRequest: some View {
    Section {
      Text(VoltString("volt_old_request", VoltDataDeletion.contact)).foregroundColor(.voltWarning)
      Button(VoltString("volt_delete_data_mail"), action: VoltDataDeletion.write).foregroundColor(.voltBrand)
      Button(VoltString("volt_old_request_done")) {
        VoltDataDeletion.confirm("volt_old_request_done", "volt_old_request_confirm", isDestructive: false) {
          core.hasOldRequest = false
          testers.objectWillChange.send()
        }
      }
      .foregroundColor(.voltBrand)
    }
  }

  // MARK: - Joining

  @ViewBuilder private var join: some View {
    // A tester of a version that did not ask for a name: only the name is missing.
    let isNaming = core.isNameless
    Section {
      Text(VoltString(isNaming ? "volt_profile_name_title" : "volt_testers_join_title"))
        .font(.title2.weight(.bold)).foregroundColor(.voltText)
      Text(VoltString(isNaming ? "volt_profile_name_intro" : "volt_testers_join_intro")).foregroundColor(.voltSecondary)
    }
    if !isNaming {
      Section {
        TextField(VoltString("volt_testers_code"), text: $code)
          .disableAutocorrection(true)
          .textInputAutocapitalization(.characters)
          .accessibilityIdentifier("invitation")
        if codeError {
          Text(VoltString("volt_testers_error_code")).font(.footnote).foregroundColor(.voltWarning)
        }
      } footer: {
        Text(VoltString("volt_ios_code_help"))
      }
    }
    Section {
      if !core.isNamed { UsernameField(testers: testers, isInvited: true, name: $name, answer: $nameAnswer) }
      // The profile already says who it is.
      if !core.isActive {
        VStack(alignment: .leading, spacing: 4) {
          TextField(VoltString("volt_testers_email"), text: $email)
            .keyboardType(.emailAddress)
            .textContentType(.emailAddress)
            .textInputAutocapitalization(.never)
            .disableAutocorrection(true)
          Text(VoltString("volt_testers_email_help")).font(.footnote).foregroundColor(.voltSecondary)
        }
        Toggle(VoltString("volt_testers_age"), isOn: $isOldEnough)
      }
      if let error { Text(error).font(.footnote).foregroundColor(.voltWarning) }
      VoltMainButton(title: VoltString(isBusy ? "volt_testers_joining" :
          isNaming ? "volt_profile_save" : "volt_testers_join"), action: enter)
        .disabled(isBusy)
    }
    Section {
      if !isNaming, code.isEmpty { Text(VoltString("volt_testers_join_what")).foregroundColor(.voltSecondary) }
      if !core.isActive {
        Button(VoltString("volt_profile_without_code")) { VoltScreens.openProfile() }.foregroundColor(.voltBrand)
      }
      Button(VoltString("volt_testers_notice"), action: VoltDataDeletion.openNotice).foregroundColor(.voltBrand)
    } footer: {
      Text(VoltString("volt_ios_no_measure"))
    }
  }

  private func enter() {
    let isNaming = core.isNameless
    let invitation = PhoneTesters.companion.invitation(typed: code)
    // Empty, the server says whether it is needed: a code for changing phones finds the name of its owner.
    let typed = core.isNamed ? "" : name.trimmingCharacters(in: .whitespaces)
    codeError = invitation == nil && !isNaming
    error = nil
    if codeError { return }
    if !typed.isEmpty || isNaming, !PhoneTesters.companion.isWellFormed(username: typed) {
      return nameAnswer = "bad_username"
    }
    guard core.isActive || isOldEnough else { return error = VoltString("volt_testers_error_age") }
    // The whole link pasted in the field names the maps too.
    let departments = PhoneTesters.companion.departmentsIn(typed: code)
    if !departments.isEmpty { core.departments = departments }
    isBusy = true
    if core.isActive {
      core.enter(username: typed, code: isNaming ? nil : invitation, done: answered)
    } else {
      core.enroll(code: invitation ?? "", username: typed, email: email.trimmingCharacters(in: .whitespaces),
                  age15: isOldEnough, done: answered)
    }
  }

  private func answered(_ answer: PhoneTesterAnswer) {
    isBusy = false
    testers.keepCode(answer)
    if answer.isDone {
      if testers.recoveryCode == nil { entered() }
    } else if VoltTexts.username(answer.error, isInvited: true) != nil {
      nameAnswer = answer.error
    } else {
      error = VoltTexts.joining(answer.error)
    }
  }

  private func entered() {
    // The name may have been taken and the invitation refused.
    isJoining = Self.mustJoin(core)
    if isJoining { return }
    // Opened by the first run, which goes on with the vehicle and the maps.
    if !VoltScreens.backToFirstRun() { refresh() }
  }

  // MARK: - The tester's space

  private var isClosed: Bool { core.hasEnded || core.isLeaving }

  @ViewBuilder private var home: some View {
    Section {
      VStack(alignment: .leading, spacing: 4) {
        Text(VoltString("volt_testers_hello", core.username ?? core.name))
          .font(.title2.weight(.bold)).foregroundColor(.voltText)
        Text(status).foregroundColor(.voltSecondary)
        if core.isDefective { Text(VoltString("volt_ios_defective")).foregroundColor(.voltWarning) }
      }
      .accessibilityElement(children: .combine)
    }
    if core.hasEnded || !core.withdrawals.isEmpty { ended }
    if let suspension = core.suspension { SuspensionView(testers: testers, suspension: suspension) }
    if !isClosed {
      if core.suspension == nil {
        reporting
        missions
      }
      mine
      account
    }
    leaving
  }

  private var status: String {
    let state = core.hasEnded ? "volt_testers_status_ended" :
      core.suspension != nil ? "volt_suspended_title" : "volt_testers_status_off"
    return "\(VoltString(state))\n\(VoltString("volt_testers_ctx_app")) \(VoltReportContext.app)"
  }

  /// What stopped on this phone, and whether the server confirmed what was asked of it.
  private var ended: some View {
    let waiting = core.withdrawals
    let text = if core.hasEnded {
      waiting.isEmpty ? "volt_testers_ended" : "volt_withdraw_unknown"
    } else {
      waiting == [.programme] ? "volt_withdraw_waiting_quit" : "volt_withdraw_waiting"
    }
    return Section {
      // A text without the address ignores it.
      Text(text == "volt_testers_ended" ? VoltString(text) : VoltString(text, VoltDataDeletion.contact))
        .foregroundColor(.voltText)
      if core.hasEnded {
        Button(VoltString("volt_testers_rejoin")) { isJoining = true }.foregroundColor(.voltBrand)
      }
    }
  }

  private var reporting: some View {
    Section {
      VoltMainButton(title: VoltString("volt_testers_report")) { VoltScreens.openReport(nil) }
      if core.waitingReports > 0 {
        Text(VoltString("volt_testers_waiting", Int(core.waitingReports))).font(.footnote).foregroundColor(.voltSecondary)
      }
      ForEach(reports.marked, id: \.timeMs) { moment in
        VoltRow(title: VoltString("volt_testers_marked", VoltTexts.moment(moment.timeMs)), symbol: "flag") {
          VoltScreens.openReport(moment)
        }
        .swipeActions {
          Button(VoltString("volt_testers_marked_drop"), role: .destructive) {
            reports.forget(moment: moment)
            testers.objectWillChange.send()
          }
        }
      }
    }
  }

  @ViewBuilder private var missions: some View {
    if !core.missions.isEmpty {
      Section(header: Text(VoltString("volt_testers_missions"))) {
        ForEach(core.missions, id: \.id) { mission in
          VStack(alignment: .leading, spacing: 8) {
            Text(mission.title).font(.headline).foregroundColor(.voltText)
            Text(mission.body).foregroundColor(.voltText)
            Button(VoltString("volt_testers_mission_done")) { answer(mission, "done") }
            Button(VoltString("volt_testers_mission_problem")) {
              answer(mission, "problem")
              VoltScreens.openReport(nil)
            }
            Button(VoltString("volt_testers_mission_skip")) { answer(mission, "skipped") }
          }
          .foregroundColor(.voltBrand)
          .buttonStyle(.borderless)
          .padding(.vertical, 4)
        }
      }
    }
  }

  private func answer(_ mission: EvTesterMission, _ result: String) {
    core.answer(mission: mission.id, result: result) { [core] answer in
      let thanks = VoltString("volt_testers_mission_thanks")
      Toast.show(withText: answer.isDone ? thanks : VoltTexts.failure(answer, core))
    }
  }

  private var mine: some View {
    Section(header: Text(VoltString("volt_testers_mine"))) {
      if hasAsked, sent?.isEmpty ?? true {
        Text(VoltString(sent == nil ? "volt_testers_mine_offline" : "volt_testers_mine_none"))
          .foregroundColor(.voltSecondary)
      }
      ForEach(sent ?? [], id: \.id) { report in
        VStack(alignment: .leading, spacing: 4) {
          Text(VoltTexts.title(report)).font(.headline).foregroundColor(.voltText)
          Text(VoltTexts.lines([VoltTexts.moment(report.timeMs), report.comment.isEmpty ? nil : report.comment]) ?? "")
            .foregroundColor(.voltSecondary)
          if let answer = VoltTexts.answer(report) { Text(answer).foregroundColor(.voltText) }
          Button(VoltString("volt_testers_mine_delete"), role: .destructive) { erase(report) }
            .buttonStyle(.borderless)
        }
        .padding(.vertical, 4)
      }
    }
  }

  private func erase(_ report: PhoneSentReport) {
    VoltDataDeletion.confirm("volt_testers_mine_delete_title", "volt_testers_mine_delete_text",
                             button: "volt_testers_mine_delete") {
      core.eraseReport(id: report.id) { answer in
        let done = VoltString("volt_testers_mine_deleted")
        Toast.show(withText: answer.isDone ? done : VoltTexts.failure(answer, core))
        if answer.isDone { refresh() }
      }
    }
  }

  private var account: some View {
    Section {
      VoltRow(title: VoltString("volt_profile_title"),
              detail: core.username.map { VoltString("volt_profile_entry_named", $0) } ??
                VoltString("volt_profile_name_offer"), symbol: "person") { VoltScreens.openProfile() }
      if core.suspension == nil {
        VoltRow(title: VoltString("volt_testers_transfer"), detail: VoltString("volt_testers_transfer_text"),
                symbol: "iphone") {
          core.transferCode { answer, code in
            testers.transferCode = code
            if code == nil { Toast.show(withText: VoltTexts.failure(answer, core)) }
          }
        }
      }
      VoltRow(title: VoltString("volt_testers_export"), detail: VoltString("volt_ios_export_text"),
              symbol: "square.and.arrow.up") { VoltDataDeletion.export(testers) }
    } footer: {
      Text(VoltString("volt_ios_no_measure"))
    }
  }

  /// Leaving alone exists only for who has a profile to keep; else the last row says that everything goes.
  private var leaving: some View {
    Section {
      if !isClosed {
        VoltRow(title: VoltString("volt_testers_erase_telemetry"),
                detail: VoltString("volt_testers_erase_telemetry_summary"), symbol: "trash", isDestructive: true) {
          VoltDataDeletion.confirm("volt_testers_erase_telemetry", "volt_testers_erase_telemetry_text") {
            VoltDataDeletion.withdraw(.telemetry, testers, done: "volt_testers_telemetry_erased")
          }
        }
        if core.username != nil {
          VoltRow(title: VoltString("volt_testers_quit"), detail: VoltString("volt_testers_quit_summary"),
                  symbol: "rectangle.portrait.and.arrow.right", isDestructive: true) {
            VoltDataDeletion.confirm("volt_testers_quit", "volt_testers_quit_text") {
              VoltDataDeletion.withdraw(.programme, testers, done: "volt_testers_left",
                                        waiting: "volt_withdraw_waiting_quit") { VoltScreens.goBack() }
            }
          }
        }
      }
      let row = core.username != nil ? "volt_testers_delete_profile" : "volt_testers_leave"
      VoltRow(title: VoltString(row), symbol: "trash", isDestructive: true) {
        VoltDataDeletion.confirm(row, "\(row)_text") {
          if core.hasEnded {
            // Nothing left to call the server with: the phone forgets the access, the web page asks for the rest.
            VoltDataDeletion.askOnThePage(testers) { VoltScreens.goBack() }
            core.forget()
          } else {
            VoltDataDeletion.withdraw(.all, testers, done: "volt_testers_left") { VoltScreens.goBack() }
          }
        }
      }
    }
  }

  /// Asks the server for the profile and the reports; the screen already shows what the phone knows.
  private func refresh() {
    if isJoining, !Self.mustJoin(core), !core.hasEnded { isJoining = false }
    guard !isJoining, core.isActive else { return }
    core.sync {
      core.reports { reports in
        sent = reports
        hasAsked = true
      }
    }
  }
}
