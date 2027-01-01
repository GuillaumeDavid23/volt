import SwiftUI
import VoltEvCore

/// « Comment s'est passé votre trajet ? »: two taps are enough. The note stays on the phone; a tester may also send it.
struct TripNoteView: View {
  let notes: PhoneTripNotes
  let testers: VoltTesters
  let trip: PhoneEndedTrip

  @State private var rating: EvTripRating?
  @State private var topics: Set<String> = []
  @State private var comment = ""
  /// Never ticked beforehand.
  @State private var isSent = false

  var body: some View {
    VoltList {
      Section {
        Picker("", selection: $rating) {
          ForEach(EvTripRating.entries, id: \.name) { Text(VoltTexts.title($0)).tag(Optional($0)) }
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .accessibilityIdentifier("rating")
      } header: {
        Text(VoltTexts.guided(minutes: Int(trip.minutes), km: trip.km?.doubleValue))
      }
      Section(header: Text(VoltString("volt_feedback_topics"))) {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104))], spacing: 8) {
          ForEach(EvTripTopic.entries, id: \.name, content: chip)
        }
        TextField(VoltString("volt_feedback_comment_hint"), text: $comment)
      }
      Section {
        if trip.marks > 0 {
          Button(VoltString("volt_testers_trip_markers", Int(trip.marks)), action: VoltScreens.describeMarks)
            .foregroundColor(.voltBrand)
        }
        if testers.core.isTester {
          Toggle(isOn: $isSent) { Text(VoltString("volt_testers_trip_send")).font(.footnote) }
        }
        VoltMainButton(title: VoltString("volt_feedback_save"), action: save).disabled(rating == nil)
        Button(VoltString("volt_feedback_never"), action: refuse).foregroundColor(.voltBrand)
      } footer: {
        Text(VoltString("volt_feedback_private"))
      }
    }
    // « Pas maintenant »: does nothing once it is answered.
    .onDisappear(perform: notes.skip)
    .accessibilityIdentifier("tripNote")
  }

  private var chosen: [EvTripTopic] { EvTripTopic.entries.filter { topics.contains($0.name) } }

  private func chip(_ topic: EvTripTopic) -> some View {
    let isOn = topics.contains(topic.name)
    return Button { topics.formSymmetricDifference([topic.name]) } label: {
      Text(VoltTexts.title(topic)).font(.subheadline).lineLimit(1).minimumScaleFactor(0.8)
        .frame(maxWidth: .infinity, minHeight: 36)
        .foregroundColor(isOn ? .voltSurface : .voltText)
        .background(isOn ? Color.voltBrand : Color.voltBackground)
        .cornerRadius(18)
    }
    // Without it, a touch in the row presses them all.
    .buttonStyle(.plain)
    .accessibilityAddTraits(isOn ? .isSelected : [])
  }

  private func save() {
    guard let rating else { return }
    let comment = comment.trimmingCharacters(in: .whitespacesAndNewlines)
    notes.save(trip: trip, rating: rating, topics: chosen, comment: comment)
    if isSent, testers.core.isTester {
      let words = [chosen.map(VoltTexts.title).joined(separator: ", "), comment].filter { !$0.isEmpty }
      _ = notes.send(id: UUID().uuidString.lowercased(), trip: trip, rating: rating,
                     words: words.joined(separator: "\n"), versionCode: VoltTesters.versionCode)
    }
    Toast.show(withText: VoltString("volt_feedback_thanks"))
    VoltScreens.closeSheet()
  }

  private func refuse() {
    notes.asks = false
    Toast.show(withText: VoltString("volt_feedback_never_done"))
    VoltScreens.closeSheet()
  }
}

/// « Retours de trajet »: the driver's own notes, shared only if they choose to.
struct TripNotesView: View {
  let notes: PhoneTripNotes
  @State private var asks: Bool
  @State private var all: [PhoneTripNote]
  @State private var isClearing = false

  init(notes: PhoneTripNotes) {
    self.notes = notes
    _asks = State(initialValue: notes.asks)
    _all = State(initialValue: notes.all)
  }

  var body: some View {
    VoltList {
      Section {
        Toggle(VoltString("volt_feedback_ask_setting"), isOn: $asks)
      }
      Section {
        if all.isEmpty { Text(VoltString("volt_feedback_empty")).foregroundColor(.voltSecondary) }
        ForEach(all, id: \.timeMs) { Text(VoltTexts.describe($0)).foregroundColor(.voltText) }
      } footer: {
        Text(VoltString("volt_feedback_private"))
      }
      if !all.isEmpty {
        Section {
          Button(VoltString("volt_feedback_share")) {
            VoltScreens.share(all.map(VoltTexts.describe).joined(separator: "\n\n"))
          }
          .foregroundColor(.voltBrand)
          Button(VoltString("volt_feedback_clear"), role: .destructive) { isClearing = true }
        }
      }
    }
    .onChange(of: asks) { notes.asks = $0 }
    .alert(VoltString("volt_feedback_clear_confirm"), isPresented: $isClearing) {
      Button(VoltString("volt_feedback_clear"), role: .destructive) {
        notes.clear()
        all = []
      }
      Button(L("cancel"), role: .cancel) {}
    }
    .accessibilityIdentifier("tripNotes")
  }
}

extension VoltTexts {
  static func title(_ rating: EvTripRating) -> String {
    let key = switch rating {
    case .good: "volt_feedback_good"
    case .bad: "volt_feedback_bad"
    default: "volt_feedback_mixed"
    }
    return VoltString(key)
  }

  static func title(_ topic: EvTripTopic) -> String {
    let key = switch topic {
    case .route: "volt_feedback_topic_route"
    case .battery: "volt_feedback_topic_battery"
    case .charging: "volt_feedback_topic_charging"
    case .guidance: "volt_feedback_topic_guidance"
    case .cost: "volt_feedback_topic_cost"
    default: "volt_feedback_topic_app"
    }
    return VoltString(key)
  }

  /// « 42 min guidées · 38 km »
  static func guided(minutes: Int, km: Double?) -> String {
    guard let km else { return VoltString("volt_feedback_trip", minutes) }
    return VoltString("volt_feedback_trip_km", minutes, Int(km.rounded()))
  }

  static func describe(_ note: PhoneTripNote) -> String {
    let date = DateFormatter.localizedString(from: Date(timeIntervalSince1970: Double(note.timeMs) / 1000),
                                             dateStyle: .medium, timeStyle: .short)
    let size = guided(minutes: Int(note.minutes), km: note.km?.doubleValue)
    return ["\(date) · \(title(note.rating))", [size, note.vehicle].compactMap { $0 }.joined(separator: " · "),
            note.topics.map { title($0) }.joined(separator: ", "), note.comment]
      .filter { !$0.isEmpty }.joined(separator: "\n")
  }
}
