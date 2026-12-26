import SwiftUI
import VoltEvCore

/// One search field over the catalogue of vehicles, and the form for a car that is not there.
struct VehiclePickerView: View {
  let garage: VoltVehicles
  @State private var catalog: PhoneCatalog?
  @State private var query = ""
  @State private var found: [PhoneChoice] = []

  var body: some View {
    VoltList {
      Section {
        TextField(VoltString("volt_picker_hint"), text: $query)
          .disableAutocorrection(true)
          .submitLabel(.search)
          .accessibilityIdentifier("vehicleQuery")
        if let status { Text(status).font(.footnote).foregroundColor(.voltSecondary) }
      }
      Section {
        ForEach(Array(found.enumerated()), id: \.offset) { _, choice in
          Button { add(choice) } label: {
            VStack(alignment: .leading, spacing: 4) {
              Text(choice.title).foregroundColor(.voltText)
              Text(VoltTexts.describe(choice)).font(.footnote).foregroundColor(.voltSecondary)
            }
          }
        }
        Button(VoltString("volt_picker_manual"), action: VoltScreens.openManualForm).foregroundColor(.voltBrand)
      } footer: {
        Text(credit).tint(.voltBrand)
      }
    }
    .task {
      catalog = await garage.catalog.value
      search()
    }
    .onChange(of: query) { _ in search() }
  }

  private var status: String? {
    if catalog == nil { return VoltString("volt_picker_loading") }
    if query.trimmingCharacters(in: .whitespaces).isEmpty { return VoltString("volt_picker_suggestions") }
    return found.isEmpty ? VoltString("volt_picker_none") : nil
  }

  /// The names of the sources, each a link to its page.
  private var credit: AttributedString {
    let names = (catalog?.sources ?? []).map { "[\($0.name) (\($0.licence))](\($0.url))" }.joined(separator: " ; ")
    guard !names.isEmpty else { return AttributedString() }
    let text = VoltString("volt_picker_sources", names)
    return (try? AttributedString(markdown: text)) ?? AttributedString(text)
  }

  private func search() {
    found = catalog?.search(query: query) ?? []
  }

  private func add(_ choice: PhoneChoice) {
    garage.add(choice)
    VoltScreens.leaveForm()
  }
}
