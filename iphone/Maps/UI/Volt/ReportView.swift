import PhotosUI
import SwiftUI
import VoltEvCore

/// Reporting a problem or an idea: VoltReportActivity of Android. The form exists only while the car is stopped and
/// shows every value that leaves. Nothing leaves without the agreement asked for each report, never ticked beforehand.
struct ReportView: View {
  let testers: VoltTesters
  let reports: PhoneTesterReports
  let moment: PhoneMoment
  @StateObject private var position = VoltPosition()
  @State private var category: EvReportCategory?
  @State private var comment = ""
  @State private var withContext = true
  @State private var withPlace = false
  @State private var hasConsent = false
  @State private var picture: UIImage?
  @State private var isPicking = false

  /// [marked]: the moment to describe; nil for now.
  init(testers: VoltTesters, reports: PhoneTesterReports, marked: PhoneMoment?) {
    self.testers = testers
    self.reports = reports
    moment = marked ?? reports.now(context: VoltReportContext.now())
  }

  var body: some View {
    // What was typed stays: it is only hidden until the next stop.
    ZStack {
      form.opacity(position.isDriving ? 0 : 1).accessibilityHidden(position.isDriving)
      if position.isDriving { driving }
    }
    // The agreement is for what was shown when it was given.
    .onChange(of: withContext) { _ in hasConsent = false }
    .onChange(of: withPlace) { _ in hasConsent = false }
    .sheet(isPresented: $isPicking) {
      PicturePicker { picked in
        isPicking = false
        guard let picked else { return }
        picture = picked
        hasConsent = false
      }
    }
    .accessibilityIdentifier("report")
  }

  private var driving: some View {
    VStack(spacing: 16) {
      Text(VoltString("volt_testers_report_driving")).font(.title2.weight(.bold)).foregroundColor(.voltText)
      Text(VoltString("volt_testers_report_driving_text")).foregroundColor(.voltSecondary)
      VoltMainButton(title: VoltString("volt_testers_mark_button")) {
        VoltScreens.markMoment()
        VoltScreens.goBack()
      }
    }
    .multilineTextAlignment(.center)
    .padding(24)
    .frame(maxWidth: .infinity, maxHeight: .infinity)
    .background(Color.voltBackground)
  }

  private var form: some View {
    VoltList {
      Section(header: Text(VoltString("volt_testers_report_what"))) {
        ForEach(EvReportCategory.entries, id: \.id) { choice in
          Button { category = choice } label: {
            HStack {
              Text(VoltTexts.title(choice)).foregroundColor(.voltText)
              Spacer()
              if category == choice { Image(systemName: "checkmark").foregroundColor(.voltBrand) }
            }
          }
          .accessibilityAddTraits(category == choice ? .isSelected : [])
        }
      }
      Section(header: Text(VoltString("volt_testers_report_comment"))) {
        TextEditor(text: $comment).frame(minHeight: 90).accessibilityLabel(VoltString("volt_testers_report_comment"))
      }
      Section {
        Toggle(VoltString("volt_testers_report_context"), isOn: $withContext)
        Toggle(isOn: $withPlace) {
          VStack(alignment: .leading, spacing: 2) {
            Text(VoltString("volt_testers_report_place"))
            Text(VoltString("volt_testers_report_place_text")).font(.footnote).foregroundColor(.voltSecondary)
          }
        }
        .disabled(!moment.hasPlace)
        if let picture {
          Image(uiImage: picture).resizable().scaledToFit().frame(maxHeight: 240).accessibilityHidden(true)
          Text(VoltString("volt_testers_report_shot_note")).font(.footnote).foregroundColor(.voltSecondary)
        }
        Button(VoltString(picture == nil ? "volt_testers_report_shot" : "volt_testers_report_shot_remove")) {
          if picture == nil {
            isPicking = true
          } else {
            picture = nil
            hasConsent = false
          }
        }
        .foregroundColor(.voltBrand)
      }
      Section(header: Text(VoltString("volt_testers_report_preview"))) {
        Text(VoltTexts.preview(moment, withContext: withContext, withPlace: withPlace))
          .font(.footnote).foregroundColor(.voltSecondary)
      }
      Section {
        Toggle(VoltString("volt_testers_report_consent"), isOn: $hasConsent).accessibilityIdentifier("consent")
        VoltMainButton(title: VoltString("volt_testers_report_send"), action: send)
      } footer: {
        Text(VoltString("volt_testers_report_consent_text"))
      }
    }
  }

  private func send() {
    guard let category else { return Toast.show(withText: VoltString("volt_testers_report_pick")) }
    guard hasConsent else { return Toast.show(withText: VoltString("volt_testers_report_consent_missing")) }
    let isStored = reports.send(id: UUID().uuidString.lowercased(), moment: moment, category: category,
                                comment: comment.trimmingCharacters(in: .whitespacesAndNewlines),
                                withContext: withContext, withPlace: withPlace, versionCode: VoltTesters.versionCode,
                                screenshotBase64: picture.flatMap(PicturePicker.jpeg)?.base64EncodedString())
    Toast.show(withText: VoltString(isStored ? "volt_testers_report_sent" : "volt_testers_report_failed"))
    guard isStored else { return }
    if moment.isMarked { reports.forget(moment: moment) }
    testers.objectWillChange.send()
    VoltScreens.goBack()
  }
}

/// What a report can say of the app, shown to the tester before it leaves.
enum VoltReportContext {
  static var app: String { "\(AppInfo.shared().bundleVersion) (\(AppInfo.shared().buildNumber))" }

  static func now() -> PhoneReportContext {
    let router = RoutingManager.routingManager
    return PhoneReportContext(app: app, system: UIDevice.current.systemVersion, model: AppInfo.shared().deviceModel,
                              remainingKm: router.isOnRoute ? KotlinDouble(value: router.voltRemaining.km) : nil,
                              isCarPlay: CarPlayService.shared.isCarplayActivated, here: VoltPosition().here)
  }
}

/// One picture chosen by the tester: the app never sees the others, and asks for no access to them.
struct PicturePicker: UIViewControllerRepresentable {
  private static let maxSide: CGFloat = 1600
  private static let quality: CGFloat = 0.8

  let picked: (UIImage?) -> Void

  func makeUIViewController(context: Context) -> PHPickerViewController {
    var configuration = PHPickerConfiguration()
    configuration.filter = .images
    let picker = PHPickerViewController(configuration: configuration)
    picker.delegate = context.coordinator
    return picker
  }

  func updateUIViewController(_: PHPickerViewController, context _: Context) {}

  func makeCoordinator() -> Coordinator { Coordinator(picked: picked) }

  /// Drawn again: smaller, and without the place and the phone a picture file can carry.
  static func redrawn(_ image: UIImage) -> UIImage {
    let scale = min(1, maxSide / max(image.size.width, image.size.height, 1))
    let size = CGSize(width: max(1, image.size.width * scale), height: max(1, image.size.height * scale))
    let format = UIGraphicsImageRendererFormat()
    format.scale = 1
    return UIGraphicsImageRenderer(size: size, format: format).image { _ in
      image.draw(in: CGRect(origin: .zero, size: size))
    }
  }

  static func jpeg(_ image: UIImage) -> Data? { image.jpegData(compressionQuality: quality) }

  final class Coordinator: NSObject, PHPickerViewControllerDelegate {
    private let picked: (UIImage?) -> Void

    init(picked: @escaping (UIImage?) -> Void) {
      self.picked = picked
    }

    func picker(_: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
      guard let provider = results.first?.itemProvider, provider.canLoadObject(ofClass: UIImage.self) else {
        return picked(nil)
      }
      provider.loadObject(ofClass: UIImage.self) { [picked] object, _ in
        let image = (object as? UIImage).map(PicturePicker.redrawn)
        DispatchQueue.main.async { picked(image) }
      }
    }
  }
}
