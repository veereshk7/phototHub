import SwiftUI

struct ContentView: View {
    @EnvironmentObject private var store: HubStore
    @State private var selectedTab: Int = 0

    var body: some View {
        TabView(selection: $selectedTab) {
            SendView(onOpenBrowse: { selectedTab = 1 })
                .tabItem {
                    Label("Send", systemImage: "paperplane.fill")
                }
                .tag(0)

            RemoteGalleryView(onOpenSend: { selectedTab = 0 })
                .tabItem {
                    Label("Browse", systemImage: "photo.on.rectangle.angled")
                }
                .tag(1)

            SettingsView()
                .tabItem {
                    Label("Settings", systemImage: "gearshape.fill")
                }
                .tag(2)
        }
        .onAppear {
            store.discovery.start()
        }
        .onDisappear {
            store.discovery.stop()
        }
    }
}
