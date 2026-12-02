import Foundation

/// In-app language switching. An empty code follows the system language.
enum Lang {
    static let available: [(code: String, name: String)] = [
        ("en", "English"), ("fr", "Français"), ("de", "Deutsch"), ("ru", "Русский"),
        ("zh-Hans", "简体中文"), ("ja", "日本語"), ("it", "Italiano"), ("es", "Español"),
        ("ko", "한국어"), ("vi", "Tiếng Việt"), ("ms", "Bahasa Melayu"), ("pt", "Português"),
        ("hu", "Magyar"), ("sk", "Slovenčina"), ("ca", "Català"),
    ]

    private(set) static var bundle: Bundle = .main
    private(set) static var code = ""

    static func set(_ c: String) {
        code = c
        if !c.isEmpty, let p = Bundle.main.path(forResource: c, ofType: "lproj"), let b = Bundle(path: p) {
            bundle = b
        } else {
            bundle = .main
        }
    }

    static var locale: Locale {
        Locale(identifier: code.isEmpty ? (Bundle.main.preferredLocalizations.first ?? "en") : code)
    }
}

func L(_ key: String) -> String {
    Lang.bundle.localizedString(forKey: key, value: nil, table: nil)
}

func LF(_ key: String, _ args: CVarArg...) -> String {
    String(format: L(key), locale: Lang.locale, arguments: args)
}

func fmtBytes(_ b: UInt64?) -> String {
    guard let b else { return "–" }
    return Int64(clamping: b).formatted(.byteCount(style: .file).locale(Lang.locale))
}

func fmtDate(_ d: Date?) -> String {
    guard let d else { return "" }
    return d.formatted(Date.FormatStyle(date: .abbreviated, time: .shortened).locale(Lang.locale))
}

func fmtPercent(_ r: Double) -> String {
    r.formatted(.percent.precision(.fractionLength(0)).locale(Lang.locale))
}
