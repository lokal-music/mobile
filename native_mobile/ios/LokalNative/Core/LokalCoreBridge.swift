import Foundation

final class LokalCoreBridge: @unchecked Sendable {
    static let shared = LokalCoreBridge()
    private let decoder = JSONDecoder()

    private init() {}

    func initialize(dbPath: String) -> Bool {
        let rawPtr = dbPath.withCString { lokal_core_init($0) }
        guard let str = consumeCString(rawPtr),
              let data = str.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return false
        }
        return (obj["ok"] as? Bool) ?? false
    }

    func version() -> String {
        consumeCString(lokal_core_version()) ?? "1.0.0"
    }

    func dispatchRaw(op: String, payload: [String: Any] = [:]) -> (ok: Bool, data: Any?, error: String?) {
        let envelope: [String: Any] = ["op": op, "payload": payload]
        guard let reqData = try? JSONSerialization.data(withJSONObject: envelope),
              let reqStr = String(data: reqData, encoding: .utf8) else {
            return (false, nil, "Failed to encode JSON dispatch request")
        }
        let rawPtr = reqStr.withCString { lokal_core_dispatch($0) }
        guard let respStr = consumeCString(rawPtr),
              let respData = respStr.data(using: .utf8),
              let respObj = try? JSONSerialization.jsonObject(with: respData) as? [String: Any] else {
            return (false, nil, "Invalid JSON response from Rust core")
        }
        let ok = (respObj["ok"] as? Bool) ?? false
        return (ok, respObj["data"], respObj["error"] as? String)
    }

    func dispatchDecode<T: Decodable>(op: String, payload: [String: Any] = [:], as type: T.Type) -> T? {
        let result = dispatchRaw(op: op, payload: payload)
        guard result.ok, let rawData = result.data, !(rawData is NSNull) else {
            return nil
        }
        guard let jsonData = try? JSONSerialization.data(withJSONObject: rawData) else {
            return nil
        }
        return try? decoder.decode(T.self, from: jsonData)
    }

    private func consumeCString(_ ptr: UnsafeMutablePointer<CChar>?) -> String? {
        guard let ptr else { return nil }
        defer { lokal_core_free_string(ptr) }
        return String(cString: ptr)
    }
}
