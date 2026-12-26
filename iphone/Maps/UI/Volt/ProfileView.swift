import SwiftUI
import VoltEvCore

/// « Mon profil »: optional, a user name and the code that finds it again. VoltProfileActivity of Android.
struct ProfileView: View {
  private enum Page {
    case edit
    case recover
    case home
  }

  @ObservedObject var testers: VoltTesters
  @State private var page: Page
  @State private var name = ""
  @State private var nameAnswer: String?
  @State private var email = ""
  @State private var isOldEnough = false
  @State private var code = ""
  @State private var error: String?
  @State private var isBusy = false

  private var core: PhoneTesters { testers.core }

  init(testers: VoltTesters) {
    self.testers = testers
    let core = testers.core
    let wasMine = core.hasEnded && core.username != nil
    _page = State(initialValue: core.isNamed ? .home : wasMine ? .recover : .edit)
    _error = State(initialValue: wasMine ? VoltString("volt_profile_ended") : nil)
  }

  var body: some View {
    VoltList {
      if let given = testers.recoveryCode {
        RecoveryCodeView(code: given) {
          testers.recoveryCode = nil
          page = .home
        }
      } else {
        switch page {
        case .edit: edit
        case .recover: recover
        case .home: home
        }
      }
    }
    // The phone only knows what the server said last: a profile erased since is not shown as if it were there.
    .onAppear { if page == .home { core.sync(done: checkEnd) } }
    .accessibilityIdentifier("profile")
  }

  private func checkEnd() {
    guard core.hasEnded, core.username != nil, page == .home else { return }
    page = .recover
    error = VoltString("volt_profile_ended")
  }

  // MARK: - Name

  @ViewBuilder private var edit: some View {
    let kind = core.isNamed ? "edit" : core.isActive ? "name" : "create"
    Section {
      Text(VoltString("volt_profile_\(kind)_title")).font(.title2.weight(.bold)).foregroundColor(.voltText)
      Text(VoltString("volt_profile_\(kind)_intro")).foregroundColor(.voltSecondary)
    }
    Section {
      UsernameField(testers: testers, isInvited: false, name: $name, answer: $nameAnswer)
      TextField(VoltString("volt_testers_email"), text: $email)
        .keyboardType(.emailAddress)
        .textContentType(.emailAddress)
        .textInputAutocapitalization(.never)
        .disableAutocorrection(true)
      // The age was declared with the invitation, or when the profile was made.
      if !core.isActive { Toggle(VoltString("volt_testers_age"), isOn: $isOldEnough) }
      errorText
    } footer: {
      Text(VoltString("volt_profile_email_help"))
    }
    Section {
      VoltMainButton(title: VoltString(isBusy ? "volt_profile_wait" :
          core.isActive ? "volt_profile_save" : "volt_profile_create"), action: save)
        .disabled(isBusy)
      if core.isNamed {
        Button(L("cancel")) { open(.home) }.foregroundColor(.voltBrand)
      } else if !core.isActive {
        Button(VoltString("volt_profile_known")) { open(.recover) }.foregroundColor(.voltBrand)
      }
      Button(VoltString("volt_testers_notice"), action: VoltDataDeletion.openNotice).foregroundColor(.voltBrand)
    }
  }

  @ViewBuilder private var errorText: some View {
    if let error { Text(error).font(.footnote).foregroundColor(.voltWarning) }
  }

  private func open(_ next: Page) {
    page = next
    error = nil
    if next == .edit {
      name = core.username ?? ""
      email = core.email ?? ""
    }
  }

  private func save() {
    let typed = name.trimmingCharacters(in: .whitespaces), mail = email.trimmingCharacters(in: .whitespaces)
    error = nil
    guard PhoneTesters.companion.isWellFormed(username: typed) else { return nameAnswer = "bad_username" }
    guard core.isActive || isOldEnough else { return error = VoltString("volt_profile_error_age") }
    isBusy = true
    if core.isActive {
      core.change(username: typed, email: mail, done: saved)
    } else {
      core.register(username: typed, email: mail, age15: isOldEnough, done: saved)
    }
  }

  private func saved(_ answer: PhoneTesterAnswer) {
    isBusy = false
    testers.keepCode(answer)
    if answer.isDone {
      open(.home)
    } else if VoltTexts.username(answer.error, isInvited: false) != nil {
      nameAnswer = answer.error
    } else {
      error = VoltTexts.profile(answer.error)
    }
  }

  // MARK: - Recovery

  @ViewBuilder private var recover: some View {
    Section {
      Text(VoltString("volt_profile_recover_title")).font(.title2.weight(.bold)).foregroundColor(.voltText)
      Text(VoltString("volt_profile_recover_intro")).foregroundColor(.voltSecondary)
    }
    Section {
      TextField(VoltString("volt_profile_recover_code"), text: $code)
        .textInputAutocapitalization(.characters)
        .disableAutocorrection(true)
      errorText
    } footer: {
      Text(VoltString("volt_profile_recover_help"))
    }
    Section {
      VoltMainButton(title: VoltString(isBusy ? "volt_profile_wait" : "volt_profile_recover")) {
        error = nil
        guard let found = PhoneTesters.companion.recoveryCode(typed: code) else {
          return error = VoltString("volt_profile_recover_unknown")
        }
        isBusy = true
        core.recover(code: found, done: saved)
      }
      .disabled(isBusy)
      Button(VoltString("volt_profile_recover_back")) { open(.edit) }.foregroundColor(.voltBrand)
    }
  }

  // MARK: - Profile

  @ViewBuilder private var home: some View {
    Section {
      VStack(alignment: .leading, spacing: 4) {
        Text(core.username ?? "").font(.title2.weight(.bold)).foregroundColor(.voltText)
        Text(status).foregroundColor(.voltSecondary)
      }
      .accessibilityElement(children: .combine)
    }
    Section {
      VoltRow(title: VoltString("volt_profile_row_name"), detail: core.email ?? VoltString("volt_profile_row_name_none"),
              symbol: "pencil") { open(.edit) }
      VoltRow(title: VoltString("volt_profile_row_code"), detail: VoltString("volt_profile_row_code_text"),
              symbol: "key", action: newCode)
      VoltRow(title: VoltString("volt_testers_title"),
              detail: VoltString(core.isTester ? "volt_ios_testers_entry" : "volt_profile_row_testers_join"),
              symbol: "flag") { VoltScreens.openTesters() }
      VoltRow(title: VoltString("volt_testers_export"), detail: VoltString("volt_ios_export_text"),
              symbol: "square.and.arrow.up") { VoltDataDeletion.export(testers) }
    }
    .disabled(core.isLeaving)
    Section {
      VoltRow(title: VoltString("volt_testers_delete_profile"), symbol: "trash", isDestructive: true) {
        VoltDataDeletion.confirm("volt_testers_delete_profile", "volt_testers_delete_profile_text") {
          VoltDataDeletion.withdraw(.all, testers, done: "volt_testers_left") { VoltScreens.goBack() }
        }
      }
    }
  }

  private var status: String {
    if core.isLeaving { return VoltString("volt_withdraw_status") }
    if core.suspension != nil { return VoltString("volt_suspended_title") }
    return VoltString(core.isTester ? "volt_profile_status_tester" : "volt_profile_status_plain")
  }

  private func newCode() {
    VoltDataDeletion.confirm("volt_profile_row_code", "volt_profile_row_code_text", isDestructive: false) {
      core.doNewRecoveryCode { answer in
        testers.keepCode(answer)
        if answer.recoveryCode == nil { Toast.show(withText: VoltTexts.profile(answer.error)) }
        checkEnd()
      }
    }
  }
}
