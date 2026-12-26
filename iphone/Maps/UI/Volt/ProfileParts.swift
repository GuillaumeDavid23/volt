import SwiftUI
import UniformTypeIdentifiers
import VoltEvCore

/// A user name being typed, on the profile screen and on the invitation one: the same checks, said under the field.
struct UsernameField: View {
  let testers: VoltTesters
  let isInvited: Bool
  @Binding var name: String
  /// Why the name cannot be taken, as the server says it; "" for a free one, nil when nothing is known.
  @Binding var answer: String?

  private static let pause: UInt64 = 600_000_000

  var body: some View {
    VStack(alignment: .leading, spacing: 4) {
      TextField(VoltString("volt_profile_name"), text: $name)
        .textInputAutocapitalization(.never)
        .disableAutocorrection(true)
        .accessibilityIdentifier("username")
      if let error = VoltTexts.username(answer, isInvited: isInvited) {
        Text(error).font(.footnote).foregroundColor(.voltWarning)
      } else {
        let help = isInvited ? "volt_testers_name_help" : "volt_profile_name_help"
        Text(VoltString(answer == "" ? "volt_profile_name_free" : help)).font(.footnote).foregroundColor(.voltSecondary)
      }
    }
    // Asked after a pause in the typing. Without an answer nothing is said: saving decides.
    .task(id: name) {
      answer = nil
      let typed = name.trimmingCharacters(in: .whitespaces)
      guard !typed.isEmpty, typed != testers.core.username else { return }
      try? await Task.sleep(nanoseconds: Self.pause)
      guard !Task.isCancelled else { return }
      guard PhoneTesters.companion.isWellFormed(username: typed) else { return answer = "bad_username" }
      testers.core.checkUsername(name: typed) { why in
        if name.trimmingCharacters(in: .whitespaces) == typed { answer = why }
      }
    }
  }
}

/// The recovery code, given once by the server.
struct RecoveryCodeView: View {
  let code: String
  let done: () -> Void

  private static let copyLife: TimeInterval = 10 * 60

  var body: some View {
    Section {
      Text(VoltString("volt_profile_code_title")).font(.title2.weight(.bold)).foregroundColor(.voltText)
      Text(VoltString("volt_profile_code_intro")).foregroundColor(.voltSecondary)
      Text(shown).font(.title3.monospaced().weight(.semibold)).foregroundColor(.voltText)
        .frame(maxWidth: .infinity, alignment: .center)
        .privacySensitive()
        .accessibilityIdentifier("recoveryCode")
      Button(VoltString("volt_profile_code_copy")) {
        // Not on the other devices of the user, and not for long.
        UIPasteboard.general.setItems([[UTType.plainText.identifier: shown]],
                                      options: [.localOnly: true, .expirationDate: Date() + Self.copyLife])
        Toast.show(withText: VoltString("volt_profile_code_copied"))
      }
      .foregroundColor(.voltBrand)
      Text(VoltString("volt_profile_code_warning")).font(.footnote).foregroundColor(.voltWarning)
      VoltMainButton(title: VoltString("volt_profile_code_done"), action: done)
    }
  }

  private var shown: String { PhoneTesters.companion.shown(code: code) }
}

/// A row that opens a screen or starts something, its explanation under it.
struct VoltRow: View {
  let title: String
  var detail: String?
  let symbol: String
  var isDestructive = false
  let action: () -> Void

  var body: some View {
    Button(action: action) {
      HStack(spacing: 14) {
        Image(systemName: symbol).foregroundColor(tint).frame(width: 24).accessibilityHidden(true)
        VStack(alignment: .leading, spacing: 2) {
          Text(title).foregroundColor(isDestructive ? tint : .voltText)
          if let detail { Text(detail).font(.footnote).foregroundColor(.voltSecondary) }
        }
        .multilineTextAlignment(.leading)
      }
    }
  }

  private var tint: Color { isDestructive ? Color(UIColor.red) : .voltBrand }
}

/// Why the account is suspended, and how to contest it.
struct SuspensionView: View {
  let testers: VoltTesters
  let suspension: EvSuspension

  var body: some View {
    Section {
      Text(VoltString("volt_suspended_title")).font(.headline).foregroundColor(.voltWarning)
      Text(VoltTexts.why(suspension)).foregroundColor(.voltText)
      if let appeal = VoltTexts.appeal(suspension) { Text(appeal).foregroundColor(.voltText) }
      Text(VoltString("volt_suspended_keeps")).font(.footnote).foregroundColor(.voltSecondary)
      if suspension.canAppeal {
        Button(VoltString("volt_suspended_contest")) { VoltScreens.openAppeal() }.foregroundColor(.voltBrand)
      }
    }
  }
}

/// What a suspended user writes to contest it.
struct AppealView: View {
  let testers: VoltTesters
  @State private var text: String

  private static let maxLength = 2000

  init(testers: VoltTesters) {
    self.testers = testers
    _text = State(initialValue: testers.unsentAppeal)
  }

  var body: some View {
    VoltList {
      Section {
        TextEditor(text: $text).frame(minHeight: 140).accessibilityLabel(VoltString("volt_suspended_hint"))
      } header: {
        Text(VoltString("volt_suspended_hint"))
      } footer: {
        Text(VoltString("volt_suspended_help"))
      }
      VoltMainButton(title: VoltString("volt_suspended_send"), action: send)
        .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }
  }

  private func send() {
    let message = String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(Self.maxLength))
    testers.unsentAppeal = message
    VoltScreens.closeSheet()
    testers.core.appeal(message: message) { [testers] answer in
      if answer.isDone { testers.unsentAppeal = "" }
      Toast.show(withText: answer.isDone ? VoltString("volt_suspended_sent") : VoltTexts.failure(answer, testers.core))
    }
  }
}
