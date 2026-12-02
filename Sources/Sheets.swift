import AppKit
import SwiftUI

private func chooseFolder(_ start: URL?) -> URL? {
    let p = NSOpenPanel()
    p.canChooseFiles = false
    p.canChooseDirectories = true
    p.canCreateDirectories = true
    p.directoryURL = start
    return p.runModal() == .OK ? p.url : nil
}

struct SheetButtons: View {
    let confirm: String
    var disabled = false
    let onCancel: () -> Void
    let onConfirm: () -> Void

    var body: some View {
        HStack {
            Spacer()
            Button(L("cancel"), action: onCancel).keyboardShortcut(.cancelAction)
            Button(confirm, action: onConfirm)
                .keyboardShortcut(.defaultAction)
                .disabled(disabled)
        }
        .padding(.top, 8)
    }
}

struct AddSheet: View {
    @EnvironmentObject var m: ArchiveModel
    let files: [URL]

    @State private var name = ""
    @State private var location: URL = FileManager.default.homeDirectoryForCurrentUser
    @State private var format: ArchiveFormat = .sevenZ
    @State private var level = 5
    @State private var method = "LZMA2"
    @State private var split = ""
    @State private var password = ""
    @State private var encryptNames = true
    @State private var deleteAfter = false

    private let levels: [(Int, String)] = [(0, "lvl.store"), (1, "lvl.fast"), (5, "lvl.normal"), (7, "lvl.max"), (9, "lvl.ultra")]

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(L("add.title")).font(.headline)
            Form {
                TextField(L("col.name"), text: $name)
                LabeledContent(L("add.location")) {
                    HStack {
                        Text(location.path).lineLimit(1).truncationMode(.middle).foregroundStyle(.secondary)
                        Spacer()
                        Button(L("add.choose")) { if let u = chooseFolder(location) { location = u } }
                    }
                }
                Picker(L("add.format"), selection: $format) {
                    ForEach(ArchiveFormat.allCases) { Text($0.rawValue).tag($0) }
                }
                Picker(L("add.level"), selection: $level) {
                    ForEach(levels, id: \.0) { Text(L($0.1)).tag($0.0) }
                }
                .pickerStyle(.segmented)
                .disabled(format == .tar)
                Picker(L("add.method"), selection: $method) {
                    ForEach(format.methods, id: \.self) { Text($0).tag($0) }
                }
                .disabled(format == .tar || level == 0)
                Picker(L("add.split"), selection: $split) {
                    ForEach(SplitSize.all) { s in Text(s.arg.isEmpty ? L("split.none") : s.label).tag(s.arg) }
                }
                SecureField(L("add.password"), text: $password, prompt: Text(L("add.password.ph")))
                    .disabled(format == .tar)
                Toggle(L("add.encnames"), isOn: $encryptNames)
                    .disabled(format != .sevenZ || password.isEmpty)
                Toggle(L("add.delete"), isOn: $deleteAfter)
            }
            .formStyle(.columns)
            SheetButtons(confirm: L("add.go"), disabled: name.trimmingCharacters(in: .whitespaces).isEmpty,
                         onCancel: { m.sheet = nil }) {
                var n = name.trimmingCharacters(in: .whitespaces)
                if !n.lowercased().hasSuffix("." + format.rawValue) { n += "." + format.rawValue }
                let o = CreateOptions(dest: location.appendingPathComponent(n), format: format, level: level,
                                      method: method, split: split, password: password,
                                      encryptNames: encryptNames, deleteAfter: deleteAfter)
                m.create(o, files: files)
            }
        }
        .padding(20)
        .frame(width: 520)
        .onAppear(perform: setup)
        .onChange(of: format) { f in
            method = f.methods.first ?? ""
            let stem = (name as NSString).deletingPathExtension
            name = stem + "." + f.rawValue
        }
    }

    private func setup() {
        guard let first = files.first else { return }
        location = first.deletingLastPathComponent()
        let base = files.count == 1
            ? first.deletingPathExtension().lastPathComponent
            : location.lastPathComponent
        name = (base.isEmpty ? "Archive" : base) + ".7z"
    }
}

struct ExtractSheet: View {
    @EnvironmentObject var m: ArchiveModel
    @State private var dest: URL = FileManager.default.homeDirectoryForCurrentUser
    @State private var fullPaths = true
    @State private var overwrite: Overwrite = .rename
    @State private var password = ""
    @State private var reveal = true
    @State private var onlySelection = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(LF("ext.title", m.archiveURL?.lastPathComponent ?? "")).font(.headline)
            Form {
                LabeledContent(L("ext.dest")) {
                    HStack {
                        Text(dest.path).lineLimit(1).truncationMode(.middle).foregroundStyle(.secondary)
                        Spacer()
                        Button(L("add.choose")) { if let u = chooseFolder(dest.deletingLastPathComponent()) { dest = u } }
                    }
                }
                Picker(L("ext.paths"), selection: $fullPaths) {
                    Text(L("ext.full")).tag(true)
                    Text(L("ext.nopaths")).tag(false)
                }
                .pickerStyle(.segmented)
                Picker(L("ext.exists"), selection: $overwrite) {
                    ForEach(Overwrite.allCases) { Text($0.title).tag($0) }
                }
                if m.password == nil {
                    SecureField(L("add.password"), text: $password, prompt: Text(L("ext.password.ph")))
                }
                if !m.selection.isEmpty {
                    Toggle(LF("ext.selection", m.selection.count), isOn: $onlySelection)
                }
                Toggle(L("ext.reveal"), isOn: $reveal)
            }
            .formStyle(.columns)
            SheetButtons(confirm: L("tb.extract"), onCancel: { m.sheet = nil }) {
                let o = ExtractOptions(dest: dest, fullPaths: fullPaths, overwrite: overwrite,
                                       reveal: reveal, onlySelection: onlySelection)
                m.extract(o, password: password)
            }
        }
        .padding(20)
        .frame(width: 520)
        .onAppear {
            dest = m.defaultExtractDestination()
            onlySelection = !m.selection.isEmpty
        }
    }
}

struct ProgressSheet: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(m.progressTitle).font(.headline)
            ProgressView(value: m.progress)
            HStack {
                Text(m.progressDetail).lineLimit(1).truncationMode(.middle)
                Spacer()
                Text(fmtPercent(m.progress)).monospacedDigit()
            }
            .font(.caption)
            .foregroundStyle(.secondary)
            HStack {
                Spacer()
                Button(L("cancel")) { m.cancelJob() }.keyboardShortcut(.cancelAction)
            }
        }
        .padding(20)
        .frame(width: 420)
        .interactiveDismissDisabled()
    }
}

struct PasswordSheet: View {
    @EnvironmentObject var m: ArchiveModel
    let wrong: Bool
    @State private var pw = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: "lock.fill").font(.title2).foregroundStyle(Color.accentColor)
                Text(L("pw.title")).font(.headline)
            }
            Text(wrong ? L("pw.wrong") : L("pw.msg")).foregroundStyle(wrong ? .red : .secondary)
            SecureField(L("add.password"), text: $pw)
                .textFieldStyle(.roundedBorder)
                .onSubmit { if !pw.isEmpty { m.submitPassword(pw) } }
            SheetButtons(confirm: L("ok"), disabled: pw.isEmpty, onCancel: { m.cancelPassword() }) {
                m.submitPassword(pw)
            }
        }
        .padding(20)
        .frame(width: 380)
    }
}

struct InfoSheet: View {
    @EnvironmentObject var m: ArchiveModel

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(L("info.title")).font(.headline)
            Form {
                LabeledContent(L("col.name"), value: m.archiveURL?.lastPathComponent ?? "")
                LabeledContent(L("info.files"), value: "\(m.fileCount)")
                LabeledContent(L("info.folders"), value: "\(m.folderCount)")
                LabeledContent(L("info.size"), value: fmtBytes(m.totalSize))
                ForEach(Array(m.props.enumerated()), id: \.offset) { _, p in
                    LabeledContent(p.0, value: p.0.hasSuffix("Size") ? (UInt64(p.1).map { fmtBytes($0) } ?? p.1) : p.1)
                }
            }
            .formStyle(.columns)
            .textSelection(.enabled)
            HStack {
                Spacer()
                Button(L("ok")) { m.sheet = nil }.keyboardShortcut(.defaultAction)
            }
        }
        .padding(20)
        .frame(width: 440)
    }
}
