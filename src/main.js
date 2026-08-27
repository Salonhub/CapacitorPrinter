/*
	Sheet printing through the operating system's own print dialog.

	One job: hand a PDF to iOS's UIPrintInteractionController or Android's
	PrintManager and report what the user did with it. HTML is not a content
	type here — the caller converts to PDF first, because both platforms want
	a paginated document and neither renders HTML for print on our behalf.

	The promise resolves only once the print UI is finished with, so
	`completed` and `cancelled` are distinguishable. That is the whole reason
	this plugin exists.
*/

const plugin = () => window.Capacitor.Plugins.SheetPrinter;

/* The native side mirrors its logcat/Console lines as retained `log` events
   (no adb on production SmartPOS devices); re-log them on the webview console
   so the app's diagnostics telemetry ships them. */
let nativeLogAttached = false;

function attachNativeLog() {
	if (nativeLogAttached) {
		return;
	}
	nativeLogAttached = true;

	try {
		plugin().addListener('log', (event) => {
			console.log('[SH-POS][Printer/native]', event && event.message);
		});
	} catch (e) {
		nativeLogAttached = false;
	}
}

/*
	Accepts what the app happens to have: a `base64:` prefix (how the sheet
	printer adapter has always called this), a full `data:application/pdf;base64,`
	URL, or bare base64. Normalises to bare base64 — the native sides decode
	exactly that and nothing else.
*/

function normalize(content) {
	if (typeof content !== 'string') {
		throw new TypeError('content must be a base64 string');
	}

	if (content.startsWith('base64:')) {
		content = content.slice(7);
	}

	if (content.startsWith('data:')) {
		let comma = content.indexOf(',');

		if (comma < 0) {
			throw new TypeError('content is not a valid data URL');
		}

		content = content.slice(comma + 1);
	}

	return content.trim();
}

class CapacitorPrinter {

	constructor() {
		attachNativeLog();
	}

	/*
		Print a PDF.

		    content       base64 PDF, however prefixed
		    name          job name shown in the print UI and the spooler
		    orientation   'portrait' | 'landscape'

		Resolves { outcome: 'completed' | 'cancelled' }. Rejects when the
		content is not a PDF, or the platform refused the job outright.
	*/

	async print({ content, name, orientation } = {}) {
		return await plugin().print({
			content: normalize(content),
			name: name || 'Document',
			orientation: orientation === 'landscape' ? 'landscape' : 'portrait'
		});
	}

	/*
		    silent    can a job print without showing the system dialog?
		    default   is a remembered printer available to print to?

		Both are false everywhere today. iOS grows a remembered printer once
		pickPrinter() lands, which is why this is asked of the native side
		rather than hardcoded here.
	*/

	async getCapabilities() {
		return await plugin().getCapabilities();
	}
}

export { CapacitorPrinter };
export default CapacitorPrinter;
