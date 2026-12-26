import Photos
import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var store: HubStore
    @State private var photoStatus: PHAuthorizationStatus = PhotoLibraryHelper.authorizationStatus()

    var body: some View {
        NavigationStack {
            Form {
                Section("Main Hub Connection") {
                    TextField("IP Address (e.g. 192.168.0.3)", text: $store.serverHost)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.decimalPad)

                    HStack {
                        Text("Port")
                        Spacer()
                        TextField("8989", value: $store.serverPort, format: .number)
                            .keyboardType(.numberPad)
                            .multilineTextAlignment(.trailing)
                            .frame(width: 90)
                    }

                    if store.isConfigured {
                        Button("Clear Saved Hub", role: .destructive) {
                            store.clearSavedHub()
                        }
                    }
                }

                Section("Permissions") {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Photo Library")
                            Text(PhotoLibraryHelper.statusDescription(photoStatus))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Button(photoStatus == .authorized ? "Settings" : "Allow") {
                            if photoStatus == .notDetermined {
                                Task {
                                    photoStatus = await PhotoLibraryHelper.requestReadWriteAccess()
                                }
                            } else if let url = URL(string: UIApplication.openSettingsURLString) {
                                UIApplication.shared.open(url)
                            }
                        }
                    }
                }

                Section("About") {
                    LabeledContent("Version", value: "1.0.0")
                    LabeledContent("Bonjour Service", value: "_photohub._tcp")
                    Text("Tip: Make sure Local Network permission is enabled in iOS Settings so PhotoHub can discover your Main Hub tablet automatically.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Settings")
            .onAppear {
                photoStatus = PhotoLibraryHelper.authorizationStatus()
            }
        }
    }
}
