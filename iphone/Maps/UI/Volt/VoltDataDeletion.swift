import SwiftUI
import VoltEvCore

/// « Supprimer mes données », and what the profile and tester screens ask before they delete: VoltDataDeletion.kt of
/// Android. A phone outside of the programme has nothing on the servers, and says so instead of pretending to delete.
enum VoltDataDeletion {
  /// Written in full wherever the page is offered: the page may be away.
  static let contact = "contact@hexoria.fr"
  /// The same request without the app.
  private static let page = AppConstants.siteURL + "suppression-donnees"
  private static let notice = AppConstants.siteURL + "testeurs-confidentialite"
  private static let copy = FileManager.default.temporaryDirectory.appendingPathComponent("voltnav-mes-donnees.json")

  static func ask(_ testers: VoltTesters) {
    let core = testers.core
    if core.hasEnded || (!core.isEnrolled && core.hasOldRequest) { return askOnThePage(testers) }
    if core.isActive {
      alert(VoltString("volt_delete_data_title"), VoltString("volt_delete_data_tester"), [
        action("volt_delete_data_accept", .destructive) { withdraw(.all, testers) },
        action("volt_delete_data_telemetry_only", .destructive) { withdraw(.telemetry, testers) },
      ])
    } else {
      alert(VoltString("volt_delete_data_title"), VoltString("volt_ios_delete_data_none"),
            [action("volt_delete_data_page") { open(page) }])
    }
  }

  /// The app cannot ask any more: the page, or a message. [closed]: once the user chose.
  static func askOnThePage(_ testers: VoltTesters, closed: @escaping () -> Void = {}) {
    let hasAsked = testers.core.hasOldRequest || !testers.core.withdrawals.isEmpty
    let text = VoltString(hasAsked ? "volt_withdraw_unknown" : "volt_delete_data_ended", contact)
    alert(VoltString("volt_delete_data_title"), text, [
      action("volt_delete_data_page") {
        open(page)
        closed()
      },
      action("volt_delete_data_mail") {
        write()
        closed()
      },
    ], cancelled: closed)
  }

  /// Says what is done: [done] once the server confirmed, else that this phone has stopped and the server has not
  /// answered yet.
  static func withdraw(_ what: PhoneWithdrawal, _ testers: VoltTesters, done: String = "volt_delete_data_done",
                       waiting: String = "volt_withdraw_waiting", confirmed: @escaping () -> Void = {}) {
    try? FileManager.default.removeItem(at: copy)
    testers.core.withdraw(what: what) { isConfirmed in
      if isConfirmed.boolValue {
        Toast.show(withText: VoltString(done))
        confirmed()
      } else if testers.core.hasEnded {
        // Refused, not away: asking again would change nothing.
        askOnThePage(testers)
      } else {
        alert(nil, VoltString(waiting, contact), [action("volt_delete_data_mail", then: write)], cancel: L("ok"))
      }
    }
  }

  static func confirm(_ title: String, _ text: String, button: String? = nil, isDestructive: Bool = true,
                      then act: @escaping () -> Void) {
    alert(VoltString(title), VoltString(text), [action(button ?? title, isDestructive ? .destructive : .default, then: act)])
  }

  /// Everything the server holds about this user, in a file to keep or send.
  static func export(_ testers: VoltTesters) {
    testers.core.export { answer in
      guard answer.isDone, (try? Data(answer.text.utf8).write(to: copy, options: .completeFileProtection)) != nil else {
        return Toast.show(withText: VoltTexts.failure(answer, testers.core))
      }
      VoltScreens.share(copy) { try? FileManager.default.removeItem(at: copy) }
    }
  }

  static func openNotice() { open(notice) }

  static func write() {
    let subject = VoltString("volt_delete_data_title").addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
    open("mailto:\(contact)?subject=\(subject)")
  }

  /// Without an app for it, its address and the contact are shown instead.
  private static func open(_ address: String) {
    guard let url = URL(string: address) else { return }
    UIApplication.shared.open(url) { isOpen in
      if !isOpen { Toast.show(withText: url.scheme == "mailto" ? contact : "\(address)\n\(contact)") }
    }
  }

  private static func action(_ title: String, _ style: UIAlertAction.Style = .default,
                             then act: @escaping () -> Void) -> UIAlertAction {
    UIAlertAction(title: VoltString(title), style: style) { _ in act() }
  }

  private static func alert(_ title: String?, _ text: String, _ actions: [UIAlertAction], cancel: String = L("cancel"),
                            cancelled: @escaping () -> Void = {}) {
    let alert = UIAlertController(title: title, message: text, preferredStyle: .alert)
    actions.forEach(alert.addAction)
    alert.addAction(UIAlertAction(title: cancel, style: .cancel) { _ in cancelled() })
    VoltScreens.present(alert)
  }
}
