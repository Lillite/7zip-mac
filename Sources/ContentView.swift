import AppKit
import SwiftUI
import UniformTypeIdentifiers

struct ToolButton: View {
    let title: String
    let symbol: String
    var tint: Color = .primary
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(systemName: symbol)
                    .font(.system(size: 15, weight: .medium))
                    .foregroundStyle(tint)
                    .frame(height: 17)
                Text(title).font(.system(size: 10))
            }
            .frame(minWidth: 46)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help(title)
    }
}

struct ContentView: View {
    @EnvironmentObject var m: ArchiveModel
    @AppStorage("appLanguage") private var lang = ""
    @State private var dropTarget = false

    var body: some View {
        let _ = Lang.set(lang)
        NavigationSplitView {
            Sidebar()
                .navigationSplitViewColumnWidth(min: 170, ideal: 200, max: 280)
        } detail: {
            VStack(spacing: 0) {
                if m.archiveURL == nil {
                    WelcomeView()
                } else {
                    PathBar()
                    Divider()
                    FileTable()
                }
                Divider()
                StatusBar()
            }
            .overlay {
                if dropTarget {
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(Color.accentColor, lineWidth: 3)
                        .padding(4)
                        .allowsHitTesting(false)
                }
            }
            .overlay(alignment: .top) {
                if m.busy {
                    ProgressView().controlSize(.small).padding(8)
                }
            }
            .onDrop(of: [.fileURL], isTargeted: $dropTarget) { providers in
                m.handleDrop(providers)
                return true
            }
        }
        .navigationTitle(m.archiveURL?.lastPathComponent ?? "7-Zip")
        .navigationSubtitle(subtitle)
        .toolbar { toolbarContent }
        .searchable(text: $m.search, placement: .toolbar, prompt: L("search"))
        .sheet(item: $m.sheet) { s in
            switch s {
            case .add(let files): AddSheet(files: files)
            case .extract: ExtractSheet()
            case .progress: ProgressSheet()
            case .password(let wrong): PasswordSheet(wrong: wrong)
            case .info: InfoSheet()
            }
        }
        .alert(item: $m.alert) { a in
            Alert(title: Text(a.title), message: Text(a.message), dismissButton: .default(Text(L("ok"))))
        }
        .confirmationDialog(LF("del.confirm", m.selection.count), isPresented: $m.confirmDelete) {
            Button(L("tb.delete"), role: .destructive) { m.deleteSelected() }
            Button(L("cancel"), role: .cancel) {}
        } message: {
            Text(L("del.msg"))
        }
        .confirmationDialog(
            LF("add.confirm", m.pendingAdd?.count ?? 0, m.archiveURL?.lastPathComponent ?? ""),
            isPresented: Binding(get: { m.pendingAdd != nil }, set: { if !$0 { m.pendingAdd = nil } })
        ) {
            Button(L("tb.add")) {
                if let urls = m.pendingAdd { m.addToArchive(urls) }
                m.pendingAdd = nil
            }
            Button(L("cancel"), role: .cancel) { m.pendingAdd = nil }
        }
        .id(lang)
    }

    private var subtitle: String {
        guard m.archiveURL != nil else { return L("status.noarchive") }
        return LF("status.items", m.fileCount) + " · " + fmtBytes(m.totalSize)
    }

    @ToolbarContentBuilder
    private var toolbarContent: some ToolbarContent {
        ToolbarItemGroup(placement: .primaryAction) {
            ToolButton(title: L("tb.add"), symbol: "plus", tint: .accentColor) { m.addButton() }
            ToolButton(title: L("tb.extract"), symbol: "arrow.down.to.line", tint: .accentColor) {
                if m.archiveURL == nil { m.openPanel() } else { m.sheet = .extract }
            }
            ToolButton(title: L("tb.test"), symbol: "checkmark.seal") { m.test() }
                .disabled(m.archiveURL == nil)
            ToolButton(title: L("tb.delete"), symbol: "trash", tint: .red) { m.confirmDelete = true }
                .disabled(m.archiveURL == nil || m.selection.isEmpty)
            ToolButton(title: L("tb.info"), symbol: "info.circle") { m.sheet = .info }
                .disabled(m.archiveURL == nil)
        }
    }
}

struct Sidebar: View {
    @EnvironmentObject var m: ArchiveModel

    private var favorites: [(String, String, FileManager.SearchPathDirectory)] {
        [(L("side.desktop"), "menubar.dock.rectangle", .desktopDirectory),
         (L("side.downloads"), "arrow.down.circle", .downloadsDirectory),
         (L("side.documents"), "doc", .documentDirectory)]
    }

    var body: some View {
        List(selection: Binding<URL?>(get: { m.archiveURL }, set: { if let u = $0, u != m.archiveURL { m.open(u) } })) {
            Section(L("side.favorites")) {
                ForEach(favorites, id: \.0) { f in
                    Button {
                        m.openPanel(in: FileManager.default.urls(for: f.2, in: .userDomainMask).first)
                    } label: {
                        Label(f.0, systemImage: f.1)
                    }
                    .buttonStyle(.plain)
                }
            }
            if !m.recents.isEmpty {
                Section(L("side.recent")) {
                    ForEach(m.recents, id: \.self) { u in
                        Label(u.lastPathComponent, systemImage: "doc.zipper")
                            .help(u.path)
                            .tag(u as URL?)
                    }
                }
                .contextMenu {
                    Button(L("side.clear")) { m.clearRecents() }
                }
            }
        }
        .listStyle(.sidebar)
    }
}

struct PathBar: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        HStack(spacing: 6) {
            Button { m.goUp() } label: { Image(systemName: "chevron.left") }
                .buttonStyle(.borderless)
                .disabled(m.currentPath.isEmpty || !m.search.isEmpty)
                .help(L("nav.up"))
            if !m.search.isEmpty {
                Text(L("search.results")).foregroundStyle(.secondary)
            } else {
                Button(m.archiveURL?.lastPathComponent ?? "") { m.currentPath = ""; m.selection = [] }
                    .buttonStyle(.plain)
                    .fontWeight(m.currentPath.isEmpty ? .semibold : .regular)
                let comps = m.currentPath.split(separator: "/").map(String.init)
                ForEach(Array(comps.enumerated()), id: \.offset) { i, c in
                    Image(systemName: "chevron.right").font(.caption2).foregroundStyle(.tertiary)
                    Button(c) {
                        m.currentPath = comps[0...i].joined(separator: "/")
                        m.selection = []
                    }
                    .buttonStyle(.plain)
                    .fontWeight(i == comps.count - 1 ? .semibold : .regular)
                }
            }
            Spacer()
        }
        .font(.system(size: 12))
        .lineLimit(1)
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
    }
}

struct FileIcon: View {
    let entry: Entry
    var body: some View {
        if entry.isFolder {
            Image(systemName: "folder.fill").foregroundStyle(Color(nsColor: .systemBlue).opacity(0.85))
                .frame(width: 18)
        } else {
            let t = UTType(filenameExtension: (entry.name as NSString).pathExtension) ?? .data
            Image(nsImage: NSWorkspace.shared.icon(for: t))
                .resizable()
                .frame(width: 18, height: 18)
        }
    }
}

struct RatioView: View {
    let ratio: Double?
    var body: some View {
        if let r = ratio {
            HStack(spacing: 6) {
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.secondary.opacity(0.2))
                    Capsule().fill(Color.green).frame(width: 50 * r)
                }
                .frame(width: 50, height: 5)
                Text(fmtPercent(r)).monospacedDigit()
            }
        }
    }
}

struct FileTable: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        Table(of: Entry.self, selection: $m.selection, sortOrder: $m.sortOrder) {
            TableColumn(L("col.name"), value: \.name) { e in
                HStack(spacing: 6) {
                    FileIcon(entry: e)
                    Text(e.name)
                    if e.encrypted {
                        Image(systemName: "lock.fill").font(.caption2).foregroundStyle(.secondary)
                    }
                }
                .help(e.path)
            }
            .width(min: 160, ideal: 240)
            TableColumn(L("col.size"), value: \.sizeSort) { e in
                Text(fmtBytes(e.size)).monospacedDigit()
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
            .width(min: 70, ideal: 90)
            TableColumn(L("col.packed"), value: \.packedSort) { e in
                Text(e.packed.map { $0 > 0 ? fmtBytes($0) : "" } ?? "").monospacedDigit()
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
            .width(min: 70, ideal: 90)
            TableColumn(L("col.ratio"), value: \.ratioSort) { e in
                RatioView(ratio: e.ratio)
            }
            .width(min: 90, ideal: 110)
            TableColumn(L("col.modified"), value: \.dateSort) { e in
                Text(fmtDate(e.modified)).foregroundStyle(.secondary)
            }
            .width(min: 110, ideal: 140)
        } rows: {
            ForEach(m.visible) { e in
                TableRow(e).itemProvider { m.dragProvider(e) }
            }
        }
        .contextMenu(forSelectionType: String.self) { ids in
            if !ids.isEmpty {
                Button(L("tb.open")) { m.activate(ids) }
                Button(L("ctx.extract")) { m.selection = ids; m.sheet = .extract }
                Divider()
                Button(L("tb.delete"), role: .destructive) { m.selection = ids; m.confirmDelete = true }
            }
        } primaryAction: { ids in
            m.activate(ids)
        }
        .onDeleteCommand { if !m.selection.isEmpty { m.confirmDelete = true } }
    }
}

struct WelcomeView: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        VStack(spacing: 10) {
            Image(systemName: "plus.rectangle.on.folder")
                .font(.system(size: 52, weight: .light))
                .foregroundStyle(Color.accentColor)
            Text(L("welcome.drop")).font(.title3.weight(.semibold))
            Text(L("welcome.sub")).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Button(L("welcome.open")) { m.openPanel() }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .padding(.top, 8)
        }
        .padding(30)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 16)
                .strokeBorder(Color.accentColor.opacity(0.6), style: StrokeStyle(lineWidth: 2, dash: [8, 6]))
        )
        .padding(18)
    }
}

struct StatusBar: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        HStack {
            if m.archiveURL == nil {
                Text(L("status.noarchive"))
            } else if m.selection.isEmpty {
                Text(LF("status.items", m.visible.count))
            } else {
                Text(LF("status.selected", m.selection.count))
            }
            Spacer()
            Text(right)
        }
        .font(.system(size: 11))
        .foregroundStyle(.secondary)
        .padding(.horizontal, 12)
        .padding(.vertical, 5)
        .background(.bar)
    }

    private var right: String {
        var parts: [String] = []
        if let t = m.prop("Type") { parts.append(t) }
        if let meth = m.prop("Method") { parts.append(meth) }
        parts.append("7-Zip " + m.sevenZipVersion)
        return parts.joined(separator: " · ")
    }
}
