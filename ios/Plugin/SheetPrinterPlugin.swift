import Foundation
import Capacitor
import UIKit
import os.log

/*
	Hardware bring-up logging, tagged so it can be filtered in Console.app /
	Xcode. os_log with %{public}@ rather than NSLog: NSLog's dynamic arguments
	are redacted to <private> in Console.app's stream.
*/
func SHPrinterLog(_ message: String) {
	os_log("[SH-POS][Printer/ios] %{public}@", type: .default, message)
}

/*
	Sheet printing through UIPrintInteractionController.

	Two things this does that a naive wrapper does not. It resolves from the
	presentation's completion handler, so `completed` and `cancelled` are told
	apart — resolving at presentation time makes every cancelled print look
	like a successful one. And on iPad it presents from a popover anchored to
	the web view, which is what UIKit requires there; the iPhone variant either
	does nothing or throws, depending on the iOS version.

	The result never echoes the document back. The PDF crossed the bridge once
	already; sending it home again doubles the cost of every print for nothing.
*/
@objc(SheetPrinterPlugin)
public class SheetPrinterPlugin: CAPPlugin {

	@objc func print(_ call: CAPPluginCall) {
		guard let content = call.getString("content"), !content.isEmpty else {
			call.reject("no_content")
			return
		}

		guard let document = Data(base64Encoded: content, options: .ignoreUnknownCharacters) else {
			call.reject("content_not_base64")
			return
		}

		/* Check the magic bytes rather than sniffing the type by decoding the
		   thing — a PDF is the only document this plugin prints, and %PDF- is
		   five bytes at offset zero. */

		guard document.starts(with: Array("%PDF-".utf8)) else {
			call.reject("content_not_pdf")
			return
		}

		let name = call.getString("name") ?? "Document"
		let landscape = call.getString("orientation") == "landscape"

		SHPrinterLog("print → name=\(name) bytes=\(document.count) landscape=\(landscape)")

		DispatchQueue.main.async {
			let info = UIPrintInfo(dictionary: nil)
			info.outputType = .general
			info.jobName = name
			info.orientation = landscape ? .landscape : .portrait

			let controller = UIPrintInteractionController.shared
			controller.printInfo = info
			controller.showsNumberOfCopies = true
			controller.printingItem = document

			let completion: UIPrintInteractionController.CompletionHandler = { _, completed, error in
				if let error = error {
					SHPrinterLog("print ← error \(error.localizedDescription)")
					call.reject("print_failed", nil, error)
					return
				}

				SHPrinterLog("print ← \(completed ? "completed" : "cancelled")")
				call.resolve(["outcome": completed ? "completed" : "cancelled"])
			}

			/* iPad has no full-screen print sheet: UIKit wants a popover with a
			   source rect. Anchor it to the middle of the web view, which is the
			   only view this plugin can be sure exists. */

			if UIDevice.current.userInterfaceIdiom == .pad, let view = self.bridge?.viewController?.view {
				let anchor = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 0, height: 0)
				controller.present(from: anchor, in: view, animated: true, completionHandler: completion)
			}
			else {
				controller.present(animated: true, completionHandler: completion)
			}
		}
	}

	@objc func getCapabilities(_ call: CAPPluginCall) {
		/* Both false until pickPrinter() lands: without a remembered printer
		   every job goes through the system dialog. */

		call.resolve([
			"silent": false,
			"default": false
		])
	}
}
