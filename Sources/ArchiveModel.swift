import AppKit
import SwiftUI
import UniformTypeIdentifiers

enum ArchiveFormat: String, CaseIterable, Identifiable {
    case sevenZ = "7z", zip, tar
    var id: String { rawValue }
    var methods: [String] {
        switch self {
        case .sevenZ: return ["LZMA2", "LZMA", "PPMd", "BZip2"]
        case .zip: return ["Deflate", "Deflate64", "BZip2", "LZMA"]
        case .tar: return []
        }
    }
}

enum Overwrite: String, CaseIterable, Identifiable {
    case rename, overwrite, skip
    var id: String { rawValue }
    var flag: String {
        switch self {
        case .rename: return "-aou"
        case .overwrite: return "-aoa"
        case .skip: return "-aos"
        }
    }
    var title: String { L("ow." + rawValue) }
}

struct SplitSize: Identifiable, Hashable {
    let arg: String
    let label: String
    var id: String { arg }
    static let all: [SplitSize] = [
        SplitSize(arg: "", label: ""),
        SplitSize(arg: "10m", label: "10 MB"),
        SplitSize(arg: "100m", label: "100 MB"),
        SplitSize(arg: "700m", label: "700 MB (CD)"),
        SplitSize(arg: "4092m", label: "4 GB (FAT32)"),
        SplitSize(arg: "4480m", label: "4,7 GB (DVD)"),
    ]
}

struct CreateOptions {
    var dest: URL
    var format: ArchiveFormat
    var level: Int
    var method: String
    var split: String
    var password: String
    var encryptNames: Bool
    var deleteAfter: Bool
}

struct ExtractOptions {
    var dest: URL
    var fullPaths = true
    var overwrite: Overwrite = .rename
    var reveal = true
    var onlySelection = false
}

enum ActiveSheet: Identifiable {
    case add([URL]), extract, progress, password(wrong: Bool), info
    var id: String {
        switch self {
        case .add: return "add"
        case .extract: return "extract"
        case .progress: return "progress"
        case .password: return "password"
        case .info: return "info"
        }
    }
}

struct AlertItem: Identifiable {
    let id = UUID()
    let title: String
    let message: String
}

let archiveExtensions: Set<String> = [
    "7z", "zip", "rar", "tar", "gz", "tgz", "bz2", "tbz", "tbz2", "xz", "txz", "zst", "lzma",
    "r00", "iso", "cab", "arj", "lzh", "lha", "wim", "cpio", "rpm", "deb", "z", "001", "xar", "apk", "jar",
]

func isArchive(_ url: URL) -> Bool {
    archiveExtensions.contains(url.pathExtension.lowercased())
}

@MainActor
final class ArchiveModel: ObservableObject {
    static let shared = ArchiveModel()

    @Published var archiveURL: URL?
    @Published var props: [(String, String)] = []
    @Published var allEntries: [Entry] = []
    @Published var children: [String: [Entry]] = [:]
    @Published var currentPath = ""
    @Published var selection = Set<String>()
    @Published var sortOrder = [KeyPathComparator(\Entry.name)]
    @Published var search = ""
    @Published var sheet: ActiveSheet?
    @Published var alert: AlertItem?
    @Published var confirmDelete = false
    @Published var busy = false
    @Published var progress: Double = 0
    @Published var progressTitle = ""
    @Published var progressDetail = ""
    @Published var recents: [URL] = []
    @Published var pendingAdd: [URL]?

    var password: String?
    /// True when the archive listing itself needed the password (7z with encrypted headers).
    private var headersEncrypted = false
    private var job: SZJob?
    private var pending: (() -> Void)?

    init() {
        recents = (UserDefaults.standard.stringArray(forKey: "recents") ?? [])
            .map { URL(fileURLWithPath: $0) }
            .filter { FileManager.default.fileExists(atPath: $0.path) }
    }

    // MARK: - Derived

    var sevenZipVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "SevenZipVersion") as? String ?? ""
    }

    var visible: [Entry] {
        var list: [Entry]
        if search.isEmpty {
            list = children[currentPath] ?? []
        } else {
            list = allEntries.filter { $0.name.localizedCaseInsensitiveContains(search) }
        }
        list.sort(using: sortOrder)
        return list.filter(\.isFolder) + list.filter { !$0.isFolder }
    }

    var fileCount: Int { allEntries.filter { !$0.isFolder }.count }
    var folderCount: Int { allEntries.filter(\.isFolder).count }
    var totalSize: UInt64 { allEntries.filter { !$0.isFolder }.reduce(0) { $0 + ($1.size ?? 0) } }

    func prop(_ k: String) -> String? { props.first { $0.0 == k }?.1 }

    /// Switches for commands that write the archive: keep new data (and headers) encrypted.
    private var updateCryptoArgs: [String] {
        guard password != nil else { return [] }
        var a = ["-p"]
        if prop("Type") == "7z" && headersEncrypted { a.append("-mhe=on") }
        if prop("Type") == "zip" { a.append("-mem=AES256") }
        return a
    }

    private var quarantine: Data? { archiveURL.flatMap { Quarantine.value(of: $0) } }

    private func entries(for ids: Set<String>) -> [Entry] {
        allEntries.filter { ids.contains($0.id) }
    }

    private func needsPassword(for paths: [String]) -> Bool {
        guard password == nil else { return false }
        if paths.isEmpty { return allEntries.contains(where: \.encrypted) }
        return allEntries.contains { e in
            e.encrypted && paths.contains { e.path == $0 || e.path.hasPrefix($0 + "/") }
        }
    }

    // MARK: - Helpers

    private func showAlert(_ title: String, _ message: String) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
            self.alert = AlertItem(title: title, message: message)
        }
    }

    private func askPassword(wrong: Bool, then action: @escaping () -> Void) {
        pending = action
        sheet = .password(wrong: wrong)
    }

    func submitPassword(_ pw: String) {
        password = pw
        let action = pending
        pending = nil
        sheet = nil
        if let action {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { action() }
        }
    }

    func cancelPassword() {
        pending = nil
        sheet = nil
    }

    func cancelJob() { job?.cancel() }

    private func perform(_ titleKey: String, _ args: [String], sheetProgress: Bool = true,
                         password pw: String? = nil) async -> SZResult {
        progress = 0
        progressTitle = L(titleKey)
        progressDetail = ""
        if sheetProgress { sheet = .progress } else { busy = true }
        let j = SZJob(args, password: pw ?? password)
        j.onProgress = { [weak self] p, d in
            Task { @MainActor in
                self?.progress = p
                if !d.isEmpty { self?.progressDetail = d }
            }
        }
        job = j
        let r = await j.run()
        job = nil
        busy = false
        return r
    }

    /// Returns true on success. Handles password prompts, cancellation and errors.
    private func check(_ r: SZResult, retry: @escaping () -> Void) -> Bool {
        if r.needsPassword {
            let hadPassword = password != nil
            password = nil
            askPassword(wrong: hadPassword, then: retry)
            return false
        }
        if sheet?.id == "progress" { sheet = nil }
        if r.cancelled { return false }
        if !r.ok {
            showAlert(L("err.title"), r.message)
            return false
        }
        return true
    }

    func clearRecents() {
        recents = []
        UserDefaults.standard.removeObject(forKey: "recents")
    }

    private func addRecent(_ url: URL) {
        recents.removeAll { $0 == url }
        recents.insert(url, at: 0)
        recents = Array(recents.prefix(8))
        UserDefaults.standard.set(recents.map(\.path), forKey: "recents")
    }

    // MARK: - Opening

    func handleURLs(_ urls: [URL], fromFinder: Bool) {
        guard !urls.isEmpty else { return }
        if urls.count == 1, isArchive(urls[0]), fromFinder || archiveURL == nil {
            open(urls[0])
        } else if archiveURL != nil && !fromFinder {
            pendingAdd = urls
        } else {
            sheet = .add(urls)
        }
    }

    func handleDrop(_ providers: [NSItemProvider]) {
        let group = DispatchGroup()
        var urls: [URL] = []
        let lock = NSLock()
        for p in providers where p.hasItemConformingToTypeIdentifier(UTType.fileURL.identifier) {
            group.enter()
            _ = p.loadObject(ofClass: URL.self) { url, _ in
                if let url { lock.lock(); urls.append(url); lock.unlock() }
                group.leave()
            }
        }
        group.notify(queue: .main) {
            self.handleURLs(urls, fromFinder: false)
        }
    }

    func openPanel(in dir: URL? = nil) {
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = true
        panel.allowsMultipleSelection = true
        panel.directoryURL = dir
        guard panel.runModal() == .OK else { return }
        let urls = panel.urls
        if urls.count == 1, isArchive(urls[0]) { open(urls[0]) } else { sheet = .add(urls) }
    }

    func addButton() {
        if archiveURL == nil { openPanel(); return }
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = true
        panel.allowsMultipleSelection = true
        guard panel.runModal() == .OK else { return }
        addToArchive(panel.urls)
    }

    func open(_ url: URL, keepPassword: Bool = false) {
        if !keepPassword { password = nil }
        Task {
            let r = await perform("tb.open", ["l", "-slt", "-sccUTF-8", "--", url.path], sheetProgress: false)
            guard check(r, retry: { [weak self] in self?.open(url, keepPassword: true) }) else { return }
            let listing = SevenZipParser.parse(r.out)
            if url != archiveURL { TempArea.clean() }
            headersEncrypted = keepPassword && password != nil
            load(listing, url: url)
        }
    }

    private func load(_ listing: Listing, url: URL) {
        var folders: [String: Entry] = [:]
        var files: [Entry] = []
        for var e in listing.entries {
            if e.isFolder {
                e.size = nil; e.packed = nil
                folders[e.path] = e
            } else {
                files.append(e)
            }
            var p = e.parent
            while !p.isEmpty {
                if folders[p] == nil { folders[p] = Entry(path: p, isFolder: true) }
                p = (p as NSString).deletingLastPathComponent
            }
        }
        for f in files {
            var p = f.parent
            while !p.isEmpty {
                if var dir = folders[p] {
                    dir.size = (dir.size ?? 0) + (f.size ?? 0)
                    if let pk = f.packed { dir.packed = (dir.packed ?? 0) + pk }
                    folders[p] = dir
                }
                p = (p as NSString).deletingLastPathComponent
            }
        }
        let all = Array(folders.values) + files
        archiveURL = url
        props = listing.props.filter { $0.0 != "Path" }
        allEntries = all
        children = Dictionary(grouping: all, by: \.parent)
        currentPath = ""
        selection = []
        search = ""
        addRecent(url)
    }

    func reload() {
        guard let a = archiveURL else { return }
        let path = currentPath
        Task {
            let r = await perform("tb.open", ["l", "-slt", "-sccUTF-8", "--", a.path], sheetProgress: false)
            guard r.ok else { return }
            load(SevenZipParser.parse(r.out), url: a)
            if children[path] != nil { currentPath = path }
        }
    }

    func closeArchive() {
        TempArea.clean()
        headersEncrypted = false
        archiveURL = nil
        allEntries = []
        children = [:]
        props = []
        currentPath = ""
        selection = []
        password = nil
    }

    // MARK: - Navigation

    func goUp() {
        guard !currentPath.isEmpty else { return }
        currentPath = (currentPath as NSString).deletingLastPathComponent
        selection = []
    }

    func activate(_ ids: Set<String>) {
        let items = entries(for: ids)
        if items.count == 1, items[0].isFolder {
            search = ""
            currentPath = items[0].path
            selection = []
            return
        }
        for e in items where !e.isFolder {
            Task { await openFromArchive(e) }
        }
    }

    // MARK: - Operations

    /// Opens a file from the archive with its default app. Anything that could run code
    /// is only revealed in the Finder, where Gatekeeper and the quarantine flag apply.
    func openFromArchive(_ e: Entry) async {
        if e.encrypted && password == nil {
            askPassword(wrong: false) { [weak self] in Task { await self?.openFromArchive(e) } }
            return
        }
        guard let url = await extractToTemp(e) else { return }
        if isExecutableLike(url) {
            NSWorkspace.shared.activateFileViewerSelecting([url])
        } else {
            NSWorkspace.shared.open(url)
        }
    }

    func extractToTemp(_ e: Entry) async -> URL? {
        guard let a = archiveURL else { return nil }
        if e.encrypted && password == nil { return nil }
        let dir = TempArea.root.appendingPathComponent(UUID().uuidString, isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true,
                                                    attributes: [.posixPermissions: 0o700])
        } catch {
            return nil
        }
        let q = quarantine
        let r = await perform("prog.extracting",
                              ["x", "-o" + dir.path, "-y", "-spd", "-sccUTF-8", "-bso0", "--", a.path, e.path],
                              sheetProgress: false)
        guard check(r, retry: {}) else { return nil }
        guard let out = TempArea.contained(e.path, in: dir),
              FileManager.default.fileExists(atPath: out.path) else { return nil }
        if let q { Quarantine.apply(q, to: out) }
        return out
    }

    func dragProvider(_ e: Entry) -> NSItemProvider {
        let p = NSItemProvider()
        p.suggestedName = e.name
        let type: UTType = e.isFolder ? .folder : (UTType(filenameExtension: (e.name as NSString).pathExtension) ?? .data)
        p.registerFileRepresentation(forTypeIdentifier: type.identifier, fileOptions: [], visibility: .all) { done in
            Task { @MainActor in
                if let url = await self.extractToTemp(e) {
                    done(url, false, nil)
                } else {
                    done(nil, false, CocoaError(.fileReadUnknown))
                }
            }
            return nil
        }
        return p
    }

    func defaultExtractDestination() -> URL {
        guard let a = archiveURL else { return FileManager.default.homeDirectoryForCurrentUser }
        var base = a.deletingPathExtension().lastPathComponent
        if base.hasSuffix(".tar") { base = String(base.dropLast(4)) }
        return a.deletingLastPathComponent().appendingPathComponent(base, isDirectory: true)
    }

    func extract(_ o: ExtractOptions, password pw: String) {
        guard let a = archiveURL else { return }
        if !pw.isEmpty { password = pw }
        let paths = o.onlySelection ? Array(selection) : []
        if needsPassword(for: paths) {
            askPassword(wrong: false) { [weak self] in self?.extract(o, password: "") }
            return
        }
        let fm = FileManager.default
        let destExisted = fm.fileExists(atPath: o.dest.path)
        let q = quarantine
        // What this extraction writes, to tag it with the archive's quarantine flag.
        let scope = paths.isEmpty ? (children[""] ?? []) : entries(for: Set(paths))
        let targets: [String] = o.fullPaths
            ? scope.map(\.path)
            : allEntries.filter { e in
                !e.isFolder && (paths.isEmpty || paths.contains { e.path == $0 || e.path.hasPrefix($0 + "/") })
              }.map(\.name)
        Task {
            let args = [o.fullPaths ? "x" : "e", "-o" + o.dest.path, o.overwrite.flag, "-y",
                        "-spd", "-sccUTF-8", "-bsp1", "-bso0", "--", a.path] + paths
            let r = await perform("prog.extracting", args)
            guard check(r, retry: { [weak self] in self?.extract(o, password: "") }) else { return }
            if let q {
                if !destExisted {
                    Quarantine.apply(q, to: o.dest)
                } else {
                    for t in targets {
                        if let u = TempArea.contained(t, in: o.dest) { Quarantine.apply(q, to: u) }
                    }
                }
            }
            if o.reveal { NSWorkspace.shared.open(o.dest) }
        }
    }

    func test() {
        guard let a = archiveURL else { return }
        if needsPassword(for: []) {
            askPassword(wrong: false) { [weak self] in self?.test() }
            return
        }
        Task {
            let r = await perform("prog.testing", ["t", "-sccUTF-8", "-bsp1", "-bso0", "--", a.path])
            guard check(r, retry: { [weak self] in self?.test() }) else { return }
            showAlert(L("test.title"), L("test.ok"))
        }
    }

    func deleteSelected() {
        guard let a = archiveURL, !selection.isEmpty else { return }
        let paths = Array(selection)
        Task {
            let r = await perform("prog.deleting",
                                  ["d", "-spd", "-sccUTF-8", "-bsp1", "-bso0"] + updateCryptoArgs + ["--", a.path] + paths)
            guard check(r, retry: { [weak self] in self?.deleteSelected() }) else { return }
            reload()
        }
    }

    func addToArchive(_ urls: [URL]) {
        guard let a = archiveURL, !urls.isEmpty else { return }
        let args = ["a", "-sccUTF-8", "-bsp1", "-bso0"] + updateCryptoArgs + ["--", a.path] + urls.map(\.path)
        Task {
            let r = await perform("prog.adding", args)
            guard check(r, retry: { [weak self] in self?.addToArchive(urls) }) else { return }
            reload()
        }
    }

    func create(_ o: CreateOptions, files: [URL]) {
        var dest = o.dest
        let fm = FileManager.default
        var n = 2
        let stem = o.dest.deletingPathExtension().lastPathComponent, ext = o.dest.pathExtension
        while fm.fileExists(atPath: dest.path) || fm.fileExists(atPath: dest.path + ".001") {
            dest = o.dest.deletingLastPathComponent().appendingPathComponent("\(stem) \(n).\(ext)")
            n += 1
        }
        var args = ["a", "-t" + o.format.rawValue, "-sccUTF-8", "-bsp1", "-bso0"]
        if o.format != .tar {
            args.append("-mx\(o.level)")
            if o.level > 0 && !o.method.isEmpty {
                args.append(o.format == .zip ? "-mm=\(o.method)" : "-m0=\(o.method)")
            }
        }
        if !o.split.isEmpty { args.append("-v" + o.split) }
        let usePassword = !o.password.isEmpty && o.format != .tar
        if usePassword {
            args.append("-p") // value is sent on stdin, not on the command line
            if o.format == .sevenZ && o.encryptNames { args.append("-mhe=on") }
            if o.format == .zip { args.append("-mem=AES256") }
        }
        if o.deleteAfter { args.append("-sdel") }
        args += ["--", dest.path] + files.map(\.path)
        let finalDest = dest
        Task {
            let r = await perform("prog.compressing", args, password: usePassword ? o.password : "")
            guard check(r, retry: {}) else { return }
            if o.split.isEmpty {
                NSWorkspace.shared.activateFileViewerSelecting([finalDest])
            } else {
                NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: finalDest.path + ".001")])
            }
        }
    }
}
