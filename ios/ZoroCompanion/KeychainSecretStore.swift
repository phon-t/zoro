import Foundation
import Security

/// Stores provider API keys exclusively in the iOS Keychain (never in UserDefaults, logs, or iCloud backups).
final class KeychainSecretStore {
    static let shared = KeychainSecretStore()
    private let service = "app.zoro.companion.keys"

    func saveApiKey(_ key: String, forProvider providerId: String) {
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        deleteApiKey(forProvider: providerId)
        guard !trimmed.isEmpty, let data = trimmed.data(using: .utf8) else { return }

        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: providerId,
            kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            kSecValueData as String: data
        ]
        SecItemAdd(query as CFDictionary, nil)
    }

    func getApiKey(forProvider providerId: String) -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: providerId,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data,
              let key = String(data: data, encoding: .utf8) else {
            return ""
        }
        return key
    }

    func deleteApiKey(forProvider providerId: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: providerId
        ]
        SecItemDelete(query as CFDictionary)
    }
}
