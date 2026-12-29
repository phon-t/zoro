import UIKit
import UniformTypeIdentifiers

/// Share Sheet extension: lets iOS users send selected text or URLs from Safari/any app into Zoro Companion.
final class ZoroShareViewController: UIViewController {
    override func viewDidLoad() {
        super.viewDidLoad()
        extractSharedItem { [weak self] sharedText in
            if let text = sharedText, let defaults = UserDefaults(suiteName: "group.app.zoro.companion") {
                defaults.set(text, forKey: "pending_shared_instruction")
            }
            self?.extensionContext?.completeRequest(returningItems: nil, completionHandler: nil)
        }
    }

    private func extractSharedItem(completion: @escaping (String?) -> Void) {
        guard let item = extensionContext?.inputItems.first as? NSExtensionItem,
              let provider = item.attachments?.first else {
            completion(nil)
            return
        }
        if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
            provider.loadItem(forTypeIdentifier: UTType.url.identifier, options: nil) { data, _ in
                completion((data as? URL)?.absoluteString)
            }
        } else if provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
            provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) { data, _ in
                completion(data as? String)
            }
        } else {
            completion(nil)
        }
    }
}
