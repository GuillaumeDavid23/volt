enum TTSSettingsSection: Int {
  case voiceInstructions
  case streetNames
  case language
}

extension TTSSettingsSection {
  var header: String? {
    switch self {
    case .voiceInstructions, .streetNames:
      nil
    case .language:
      L("pref_tts_language_title")
    }
  }

  var footer: String? {
    switch self {
    case .voiceInstructions:
      nil
    case .streetNames:
      L("pref_tts_street_names_description")
    case .language:
      L("pref_tts_download_voices_description")
    }
  }
}

enum TTSSettingsItem: Hashable {
  case voiceInstructions
  case streetNames
  case language
}

extension TTSSettingsItem {
  var title: String? {
    switch self {
    case .voiceInstructions:
      RootSettings.voiceInstructions.title
    case .streetNames:
      L("pref_tts_street_names_title")
    case .language:
      // The name of the selected language, supplied by the presenter.
      nil
    }
  }
}

struct TTSSettingsState {
  let isTTSEnabled: Bool
  let isStreetNamesTTSEnabled: Bool
  let language: TTSLanguage?
  let voice: TTSVoice?
  let playingVoice: TTSVoice?
}

typealias TTSSettingsViewController = SettingsViewController<TTSSettingsSection, TTSSettingsItem>
typealias TTSSettingsSectionViewModel = SettingsSectionViewModel<TTSSettingsSection, TTSSettingsItem>
typealias TTSSettingsItemViewModel = SettingsItemViewModel<TTSSettingsItem>
