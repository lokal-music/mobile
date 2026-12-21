import Foundation
import UIKit

/// Persistent crash + runtime diagnostic logger for Lokal Native iOS.
/// Captures uncaught NSExceptions into Application Support/last_crash.txt
/// and rotates runtime breadcrumbs in Application Support/lokal_runtime.log.
final class DiagnosticsLogger {
    static let shared = DiagnosticsLogger()

    private let lock = NSLock()
    private var ringBuffer: [String] = []
    private let maxLines = 800
    private let maxFileBytes: UInt64 = 512 * 1024
    private var installed = false

    private static let diagDir: URL? = {
        guard let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first else {
            return nil
        }
        let dir = base.appendingPathComponent("diagnostics", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }()

    private static var logFileURL: URL? { diagDir?.appendingPathComponent("lokal_runtime.log") }
    private static var crashFileURL: URL? { diagDir?.appendingPathComponent("last_crash.txt") }

    private static let isoFormatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    private static let secretPatterns: [NSRegularExpression] = {
        let patterns = [
            #"(?i)([?&](?:sp_dc|sapisid|authorization|x-api-key|api_key|apikey|cookie|token|access_token|sig|signature|n|pot|po_token)=)([^&#\s]*)"#,
            #"(?i)\b(sp_dc|sapisid|__secure-3psapisid|authorization|x-api-key|cookie|set-cookie|token|access_token|api_key)\s*[:=]\s*([^\s;,&"']+)"#
        ]
        return patterns.compactMap { try? NSRegularExpression(pattern: $0) }
    }()

    private init() {}

    func install() {
        lock.lock()
        let already = installed
        installed = true
        lock.unlock()
        if already { return }

        NSSetUncaughtExceptionHandler { exception in
            DiagnosticsLogger.shared.recordCrash(exception: exception)
        }

        let ver = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        let sys = "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion)"
        let model = UIDevice.current.model
        let rustVer = LokalCoreBridge.shared.version()
        log(
            level: "INFO",
            tag: "Startup",
            message: "Lokal Native \(ver) (\(build)) iOS=\(sys) model=\(model) rust=\(rustVer) prevCrash=\(hasCrashReport)"
        )
    }

    var hasCrashReport: Bool {
        guard let url = Self.crashFileURL,
              let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
              let size = attrs[.size] as? UInt64 else { return false }
        return size > 0
    }

    func redact(_ raw: String) -> String {
        var out = raw
        for regex in Self.secretPatterns {
            let range = NSRange(out.startIndex..., in: out)
            out = regex.stringByReplacingMatches(in: out, range: range, withTemplate: "$1<REDACTED>")
        }
        return out
    }

    func redactUri(_ raw: String?) -> String {
        guard let raw, !raw.isEmpty else { return "<none>" }
        if let qIdx = raw.firstIndex(of: "?") {
            return redact(String(raw[..<qIdx]) + "?<query>")
        }
        return redact(raw)
    }

    func log(level: String, tag: String, message: String) {
        let ts = Self.isoFormatter.string(from: Date())
        let line = "\(ts) [\(level)/\(tag)] \(redact(message))"
        lock.lock()
        if ringBuffer.count >= maxLines {
            ringBuffer.removeFirst(ringBuffer.count - maxLines + 1)
        }
        ringBuffer.append(line)
        appendLineLocked(line)
        lock.unlock()
    }

    private func appendLineLocked(_ line: String) {
        guard let url = Self.logFileURL else { return }
        if let attrs = try? FileManager.default.attributesOfItem(atPath: url.path),
           let size = attrs[.size] as? UInt64,
           size > maxFileBytes,
           let content = try? String(contentsOf: url, encoding: .utf8) {
            let kept = content.components(separatedBy: "\n").suffix(600).joined(separator: "\n") + "\n"
            try? kept.write(to: url, atomically: true, encoding: .utf8)
        }
        guard let data = (line + "\n").data(using: .utf8) else { return }
        if FileManager.default.fileExists(atPath: url.path) {
            if let handle = try? FileHandle(forWritingTo: url) {
                handle.seekToEndOfFile()
                handle.write(data)
                try? handle.close()
            }
        } else {
            try? data.write(to: url)
        }
    }

    private func recordCrash(exception: NSException) {
        let ts = Self.isoFormatter.string(from: Date())
        let ver = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        lock.lock()
        let crumbs = Array(ringBuffer.suffix(150))
        lock.unlock()

        var lines: [String] = [
            "=== LOKAL NATIVE UNCAUGHT EXCEPTION (iOS) ===",
            "Timestamp (UTC): \(ts)",
            "App: Lokal Native \(ver) (\(build))",
            "Device: \(UIDevice.current.model) | \(UIDevice.current.systemName) \(UIDevice.current.systemVersion)",
            "Name: \(exception.name.rawValue)",
            "Reason: \(redact(exception.reason ?? "<none>"))",
            "",
            "--- Stack Symbols ---"
        ]
        lines.append(contentsOf: exception.callStackSymbols)
        lines.append("")
        lines.append("--- Recent Breadcrumbs (\(crumbs.count)) ---")
        lines.append(contentsOf: crumbs)
        let body = lines.joined(separator: "\n") + "\n"
        if let url = Self.crashFileURL {
            try? body.write(to: url, atomically: true, encoding: .utf8)
        }
    }

    func clearLogs() {
        lock.lock()
        ringBuffer.removeAll()
        if let cf = Self.crashFileURL { try? FileManager.default.removeItem(at: cf) }
        if let lf = Self.logFileURL { try? FileManager.default.removeItem(at: lf) }
        lock.unlock()
    }

    func buildExportReport(stateSummary: String? = nil) -> String {
        let ts = Self.isoFormatter.string(from: Date())
        let ver = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "?"
        let build = Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "?"
        let rustVer = LokalCoreBridge.shared.version()
        let crashText: String = {
            guard let url = Self.crashFileURL,
                  let txt = try? String(contentsOf: url, encoding: .utf8),
                  !txt.isEmpty else { return "No uncaught exception recorded." }
            return redact(txt)
        }()
        let persistedLog: String = {
            guard let url = Self.logFileURL,
                  let txt = try? String(contentsOf: url, encoding: .utf8) else { return "" }
            return redact(txt)
        }()
        lock.lock()
        let crumbs = ringBuffer
        lock.unlock()

        var out: [String] = [
            "=== LOKAL NATIVE DIAGNOSTIC REPORT (iOS) ===",
            "Generated (UTC): \(ts)",
            "App: Lokal Native \(ver) (build \(build))",
            "Bundle ID: \(Bundle.main.bundleIdentifier ?? "unknown")",
            "Rust Core: \(rustVer)",
            "OS: \(UIDevice.current.systemName) \(UIDevice.current.systemVersion)",
            "Device: \(UIDevice.current.model)"
        ]
        if let stateSummary, !stateSummary.isEmpty {
            out.append("")
            out.append("=== CURRENT STATE ===")
            out.append(redact(stateSummary))
        }
        out.append("")
        out.append("=== LAST CRASH REPORT ===")
        out.append(crashText.trimmingCharacters(in: .whitespacesAndNewlines))
        out.append("")
        out.append("=== PERSISTED RUNTIME LOG ===")
        if !persistedLog.isEmpty {
            out.append(persistedLog.trimmingCharacters(in: .whitespacesAndNewlines))
        } else if !crumbs.isEmpty {
            out.append(contentsOf: crumbs)
        } else {
            out.append("(empty)")
        }
        return out.joined(separator: "\n") + "\n"
    }

    func exportToTempFile(stateSummary: String? = nil) -> URL? {
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyyMMdd-HHmmss"
        let filename = "lokal-native-logs-\(fmt.string(from: Date())).txt"
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(filename)
        let text = buildExportReport(stateSummary: stateSummary)
        do {
            try text.write(to: url, atomically: true, encoding: .utf8)
            return url
        } catch {
            return nil
        }
    }
}
