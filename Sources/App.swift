import AppKit
import SwiftUI

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationWillFinishLaunching(_ notification: Notification) {
        // Writing the password to a 7zz that already exited must not kill the app.
        signal(SIGPIPE, SIG_IGN)
        TempArea.clean()
    }

    func applicationWillTerminate(_ notification: Notification) {
        TempArea.clean()
    }

    func application(_ application: NSApplication, open urls: [URL]) {
        Task { @MainActor in ArchiveModel.shared.handleURLs(urls, fromFinder: true) }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
}

@main
struct SevenZipApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var model = ArchiveModel.shared
    @AppStorage("appLanguage") private var lang = ""

    var body: some Scene {
        let _ = Lang.set(lang)
        Window("7-Zip", id: "main") {
            ContentView()
                .environmentObject(model)
                .frame(minWidth: 780, minHeight: 440)
        }
        .defaultSize(width: 1000, height: 620)
        .commands {
            CommandGroup(replacing: .newItem) {
                Button(L("welcome.open")) { model.openPanel() }
                    .keyboardShortcut("o")
            }
            CommandMenu(L("menu.archive")) {
                Button(L("tb.add") + "…") { model.addButton() }
                    .keyboardShortcut("a", modifiers: [.command, .shift])
                Button(L("ctx.extract")) { model.sheet = .extract }
                    .keyboardShortcut("e")
                    .disabled(model.archiveURL == nil)
                Button(L("tb.test")) { model.test() }
                    .keyboardShortcut("t")
                    .disabled(model.archiveURL == nil)
                Button(L("tb.info")) { model.sheet = .info }
                    .keyboardShortcut("i")
                    .disabled(model.archiveURL == nil)
                Divider()
                Button(L("tb.delete")) { model.confirmDelete = true }
                    .keyboardShortcut(.delete)
                    .disabled(model.archiveURL == nil || model.selection.isEmpty)
            }
        }

        Settings {
            SettingsView()
        }
    }
}

struct SettingsView: View {
    @AppStorage("appLanguage") private var lang = ""

    var body: some View {
        let _ = Lang.set(lang)
        Form {
            Picker(L("settings.language"), selection: $lang) {
                Text(L("settings.system")).tag("")
                Divider()
                ForEach(Lang.available, id: \.code) { l in Text(l.name).tag(l.code) }
            }
        }
        .formStyle(.columns)
        .padding(24)
        .frame(width: 380)
        .id(lang)
    }
}
