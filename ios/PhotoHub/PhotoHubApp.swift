import SwiftUI

@main
struct PhotoHubApp: App {
    @StateObject private var store = HubStore()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
        }
    }
}
