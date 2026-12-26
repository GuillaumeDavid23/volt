import Foundation

@objcMembers
final class AppConstants: NSObject {
  override private init() {}
  static let defaultAnimationDuration: TimeInterval = 0.3
  static let fastAnimationDuration: TimeInterval = 0.15
  // The last 5% are left for validating and registering files, including applying diffs.
  static let maxProgress: Float = 0.95
  static let openStreetMapURL = "https://www.openstreetmap.org/"
  static let contactEmail = "contact@hexoria.fr"
  static let siteURL = "https://volt.hexoria.fr/"
}

var isiPad: Bool {
  if ProcessInfo.processInfo.isiOSAppOnMac {
    return true
  }
  return UIDevice.current.userInterfaceIdiom == .pad
}

/// VoltNav: the translations are shared with Organic Maps and regenerated from its files, so they are renamed when read,
/// as L() of MWMMacros.h does.
private func voltNavName(_ text: String) -> String {
  text.replacingOccurrences(of: "Organic Maps", with: "VoltNav")
    .replacingOccurrences(of: "https://omaps.app/get?kmz", with: AppConstants.siteURL)
}

func L(_ key: String) -> String { voltNavName(NSLocalizedString(key, comment: "")) }

/// Text of VoltNav.strings, written from the Android app by tools/volt/ios_design.py: English and French only.
func VoltString(_ key: String, _ values: CVarArg...) -> String {
  let text = voltText(key)
  return values.isEmpty ? text : String(format: text, locale: .current, arguments: values)
}

/// The same in the "en" or "fr" that a voice reads, whatever the language of the screens (nil: theirs).
func VoltString(_ key: String, language: String?, _ values: CVarArg...) -> String {
  let bundle = language.flatMap { Bundle.main.path(forResource: $0, ofType: "lproj") }.flatMap(Bundle.init(path:))
  let text = bundle?.localizedString(forKey: key, value: nil, table: "VoltNav") ?? voltText(key)
  let locale = language.map(Locale.init(identifier:)) ?? .current
  return values.isEmpty ? text : String(format: text, locale: locale, arguments: values)
}

/// A text of Android that changes with a number, its first value: one, or more than one.
func VoltPlural(_ key: String, _ number: Int, _ values: CVarArg...) -> String {
  let text = voltText("\(key).\(number == 1 ? "one" : "other")")
  return String(format: text, locale: .current, arguments: [number] + values)
}

private func voltText(_ key: String) -> String {
  let text = NSLocalizedString(key, tableName: "VoltNav", comment: "")
  guard text == key, let path = Bundle.main.path(forResource: "en", ofType: "lproj") else { return text }
  return Bundle(path: path)?.localizedString(forKey: key, value: nil, table: "VoltNav") ?? text
}

func L(_ key: String, languageCode: String) -> String {
  guard let path = Bundle.main.path(forResource: languageCode, ofType: "lproj"),
        let bundle = Bundle(path: path)
  else {
    LOG(.warning, "Localization bundle not found for language code: \(languageCode)")
    return L(key)
  }
  return voltNavName(NSLocalizedString(key, bundle: bundle, comment: ""))
}

func alternative<T>(iPhone: T, iPad: T) -> T { isiPad ? iPad : iPhone }

func iPadSpecific(_ f: () -> Void) {
  if isiPad {
    f()
  }
}

func iPhoneSpecific(_ f: () -> Void) {
  if !isiPad {
    f()
  }
}

func toString(_ cls: AnyClass) -> String {
  String(describing: cls)
}

func LOG(_ level: LogLevel,
         _ message: @autoclosure () -> Any,
         functionName: StaticString = #function,
         fileName: StaticString = #file,
         lineNumber: UInt = #line) {
  if Logger.canLog(level) {
    let shortFileName = URL(string: "\(fileName)")?.lastPathComponent ?? ""
    let formattedMessage = "\(shortFileName):\(lineNumber) \(functionName): \(message())"
    Logger.log(level, message: formattedMessage)
  }
}

struct Weak<T: AnyObject> {
  weak var value: T?
}
