import Foundation

/// Result of one 7zz run.
struct SZResult {
    var code: Int32
    var out: String
    var err: String
    var cancelled = false

    /// 0 = success, 1 = warnings only.
    var ok: Bool { !cancelled && (code == 0 || code == 1) }

    var needsPassword: Bool {
        guard !ok, !cancelled else { return false }
        let s = (out + "\n" + err).lowercased()
        return s.contains("wrong password")
            || s.contains("can not open encrypted archive")
            || s.contains("cannot open encrypted archive")
            || s.contains("enter password")
    }

    var message: String {
        let lines = err.split(whereSeparator: \.isNewline)
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
        if !lines.isEmpty { return lines.suffix(6).joined(separator: "\n") }
        let o = out.split(whereSeparator: \.isNewline).suffix(6).joined(separator: "\n")
        return o.isEmpty ? "7zz exit code \(code)" : o
    }
}

/// Runs the bundled 7zz binary and reports progress (-bsp1).
final class SZJob: @unchecked Sendable {
    static var executable: URL {
        Bundle.main.bundleURL.appendingPathComponent("Contents/MacOS/7zz")
    }

    private let process = Process()
    private let lock = NSLock()
    private var outData = Data()
    private var errData = Data()
    private var wasCancelled = false
    var onProgress: ((Double, String) -> Void)?

    private var stdinPassword: String?

    /// The password is never put on the command line (it would be visible with `ps`).
    /// Without `-p<value>`, 7zz reads it from standard input whenever it needs it.
    init(_ args: [String], password: String? = nil) {
        process.executableURL = SZJob.executable
        process.arguments = args
        if let pw = password, !pw.isEmpty {
            stdinPassword = pw
        } else {
            process.standardInput = FileHandle.nullDevice
        }
        var env = ProcessInfo.processInfo.environment
        env["LC_ALL"] = "en_US.UTF-8"
        process.environment = env
    }

    func cancel() {
        lock.lock(); wasCancelled = true; lock.unlock()
        if process.isRunning { process.terminate() }
    }

    private func parseProgress(_ chunk: Data) {
        guard let cb = onProgress else { return }
        let text = String(decoding: chunk, as: UTF8.self)
        let segs = text.components(separatedBy: CharacterSet(charactersIn: "\u{8}\r\n"))
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
        for s in segs.reversed() {
            guard let r = s.range(of: "%"),
                  let p = Int(s[..<r.lowerBound].trimmingCharacters(in: .whitespaces)) else { continue }
            let rest = s[r.upperBound...].split(separator: " ", maxSplits: 2).map(String.init)
            let name = rest.count == 3 ? rest[2] : ""
            cb(Double(min(max(p, 0), 100)) / 100, name)
            return
        }
    }

    func run() async -> SZResult {
        await withCheckedContinuation { (cont: CheckedContinuation<SZResult, Never>) in
            let outPipe = Pipe(), errPipe = Pipe()
            process.standardOutput = outPipe
            process.standardError = errPipe
            outPipe.fileHandleForReading.readabilityHandler = { [weak self] h in
                let d = h.availableData
                guard !d.isEmpty else { h.readabilityHandler = nil; return }
                guard let self else { return }
                self.lock.lock(); self.outData.append(d); self.lock.unlock()
                self.parseProgress(d)
            }
            errPipe.fileHandleForReading.readabilityHandler = { [weak self] h in
                let d = h.availableData
                guard !d.isEmpty else { h.readabilityHandler = nil; return }
                guard let self else { return }
                self.lock.lock(); self.errData.append(d); self.lock.unlock()
            }
            process.terminationHandler = { [weak self] p in
                outPipe.fileHandleForReading.readabilityHandler = nil
                errPipe.fileHandleForReading.readabilityHandler = nil
                let restOut = outPipe.fileHandleForReading.readDataToEndOfFile()
                let restErr = errPipe.fileHandleForReading.readDataToEndOfFile()
                guard let self else {
                    cont.resume(returning: SZResult(code: p.terminationStatus, out: "", err: ""))
                    return
                }
                self.lock.lock()
                self.outData.append(restOut)
                self.errData.append(restErr)
                let r = SZResult(code: p.terminationStatus,
                                 out: String(decoding: self.outData, as: UTF8.self),
                                 err: String(decoding: self.errData, as: UTF8.self),
                                 cancelled: self.wasCancelled)
                self.lock.unlock()
                cont.resume(returning: r)
            }
            var inPipe: Pipe?
            if stdinPassword != nil {
                let p = Pipe()
                process.standardInput = p
                inPipe = p
            }
            do {
                try process.run()
                if let p = inPipe, let pw = stdinPassword {
                    // 7zz may ask more than once (open callback, then extract/update callback).
                    let line = Data((pw + "\n").utf8)
                    let h = p.fileHandleForWriting
                    for _ in 0..<3 { try? h.write(contentsOf: line) }
                    try? h.close()
                    stdinPassword = nil
                }
            } catch {
                cont.resume(returning: SZResult(code: -1, out: "", err: error.localizedDescription))
            }
        }
    }
}

/// One item inside an archive.
struct Entry: Identifiable, Hashable {
    var path: String
    var isFolder: Bool
    var size: UInt64?
    var packed: UInt64?
    var modified: Date?
    var encrypted: Bool = false

    var id: String { path }
    var name: String { (path as NSString).lastPathComponent }
    var parent: String { (path as NSString).deletingLastPathComponent }
    var sizeSort: UInt64 { size ?? 0 }
    var dateSort: Date { modified ?? .distantPast }
    var ratio: Double? {
        guard let s = size, let p = packed, s > 0, p > 0 else { return nil }
        return max(0, 1 - Double(p) / Double(s))
    }
    var ratioSort: Double { ratio ?? -1 }
    var packedSort: UInt64 { packed ?? 0 }
}

struct Listing {
    var props: [(String, String)] = []
    var entries: [Entry] = []
}

enum SevenZipParser {
    private static let dateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return f
    }()

    /// Parses the output of `7zz l -slt`.
    static func parse(_ text: String) -> Listing {
        var listing = Listing()
        var state = 0 // 0 preamble, 1 archive props, 2 entries
        var cur: [String: String] = [:]

        func flush() {
            defer { cur = [:] }
            guard let path = cur["Path"], !path.isEmpty else { return }
            let attr = cur["Attributes"] ?? ""
            let isDir = cur["Folder"] == "+" || attr.hasPrefix("D")
            var date: Date?
            if let m = cur["Modified"], m.count >= 19 {
                date = dateFormatter.date(from: String(m.prefix(19)))
            }
            listing.entries.append(Entry(
                path: path,
                isFolder: isDir,
                size: cur["Size"].flatMap { UInt64($0) },
                packed: cur["Packed Size"].flatMap { UInt64($0) },
                modified: date,
                encrypted: cur["Encrypted"] == "+"))
        }

        for raw in text.components(separatedBy: "\n") {
            let line = raw.trimmingCharacters(in: CharacterSet(charactersIn: "\r"))
            if line == "--" && state == 0 { state = 1; continue }
            if line.hasPrefix("----------") { state = 2; cur = [:]; continue }
            if state == 0 { continue }
            if line.isEmpty {
                if state == 2 { flush() }
                continue
            }
            guard let r = line.range(of: " = ") else {
                if line.hasSuffix(" =") {
                    let k = String(line.dropLast(2))
                    if state == 2 { cur[k] = "" }
                }
                continue
            }
            let k = String(line[..<r.lowerBound]), v = String(line[r.upperBound...])
            if state == 1 { listing.props.append((k, v)) } else { cur[k] = v }
        }
        if state == 2 { flush() }
        return listing
    }
}
