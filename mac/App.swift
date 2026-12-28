import SwiftUI

@main
struct LampDesk: App {
    @StateObject private var radio = Radio()
    var body: some Scene {
        Window("Light Bar", id: "main") {
            Screen(radio: radio)
                .onDisappear { radio.stop() }
                .preferredColorScheme(.dark)
        }
        .windowResizability(.contentSize)
        .defaultPosition(.center)
    }
}
