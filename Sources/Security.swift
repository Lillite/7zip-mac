import Foundation

/// Propagates macOS's download quarantine flag from an archive to what is extracted from it,
/// like Archive Utility does, so that Gatekeeper still checks extracted apps and scripts.
enum Quarantine {
    static let name = "com.apple.quarantine"

    static func value(of url: URL) -> Data? {
        let n = getxattr(url.path, name, nil, 0, 0, 0)
        guard n > 0 else { return nil }
        var d = Data(count: n)
        let r = d.withUnsafeMutableBytes { getxattr(url.path, name, $0.baseAddress, n, 0, 0) }
        return r > 0 ? d.prefix(r) : nil
    }

    static func apply(_ q: Data, to url: URL) {
        set(q, url)
        var isDir: ObjCBool = false
        guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), isDir.boolValue,
              let en = FileManager.default.enumerator(at: url, includingPropertiesForKeys: nil) else { return }
        for case let u as URL in en { set(q, u) }
    }

    private static func set(_ q: Data, _ url: URL) {
        _ = q.withUnsafeBytes { setxattr(url.path, name, $0.baseAddress, q.count, 0, XATTR_NOFOLLOW) }
    }
}

/// Files that would run code if opened directly from the archive list.
func isExecutableLike(_ url: URL) -> Bool {
    let risky: Set<String> = ["app", "command", "tool", "sh", "bash", "zsh", "csh", "ksh", "py", "pl", "rb",
                              "pkg", "mpkg", "dmg", "scpt", "scptd", "applescript", "workflow", "action",
                              "terminal", "jar", "webloc", "inetloc", "fileloc", "dylib", "kext", "plugin",
                              "prefpane", "saver", "qlgenerator", "osax", "bundle", "xpc", "framework"]
    if risky.contains(url.pathExtension.lowercased()) { return true }
    var isDir: ObjCBool = false
    if FileManager.default.fileExists(atPath: url.path, isDirectory: &isDir), !isDir.boolValue,
       FileManager.default.isExecutableFile(atPath: url.path) { return true }
    return false
}

/// Per-user scratch folder for files opened or dragged out of an archive.
enum TempArea {
    static var root: URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("7zip-mac", isDirectory: true)
    }

    static func clean() {
        try? FileManager.default.removeItem(at: root)
    }

    /// Resolves `relative` under `base` and refuses anything that escapes it.
    static func contained(_ relative: String, in base: URL) -> URL? {
        let b = base.standardizedFileURL.resolvingSymlinksInPath().path
        let u = base.appendingPathComponent(relative).standardizedFileURL
        let resolved = u.resolvingSymlinksInPath().path
        guard resolved == b || resolved.hasPrefix(b + "/") else { return nil }
        return u
    }
}
