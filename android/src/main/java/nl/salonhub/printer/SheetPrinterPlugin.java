package nl.salonhub.printer;

import android.content.Context;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintJob;
import android.print.PrintManager;
import android.util.Base64;
import android.util.Log;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/*
    Hands a PDF to Android's print framework and reports back what happened.

    The document is written to cacheDir because PrintManager reads it through a
    file descriptor on its own schedule, after this method has returned. The
    adapter owns that file from then on and deletes it in onFinish(), which the
    framework calls however the session ends — printed, cancelled or failed.
*/
@CapacitorPlugin(name = "SheetPrinter")
public class SheetPrinterPlugin extends Plugin {

    private static final String TAG = "SH-POS/Printer";

    /* Log both to logcat AND as a retained plugin event: production SmartPOS
       devices have no adb, so the JS side re-logs these lines and telemetry
       ships them. */
    private void emitLog(String message) {
        Log.d(TAG, message);

        JSObject data = new JSObject();
        data.put("message", message);
        notifyListeners("log", data, true);
    }

    @PluginMethod
    public void print(PluginCall call) {
        String content = call.getString("content");

        if (content == null || content.isEmpty()) {
            call.reject("no_content");
            return;
        }

        byte[] document;

        try {
            document = Base64.decode(content, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            call.reject("content_not_base64");
            return;
        }

        /* Check the magic bytes rather than sniffing the type by decoding the
           thing — a PDF is the only document this plugin prints, and %PDF- is
           four bytes at offset zero. */

        if (document.length < 5 ||
            document[0] != '%' || document[1] != 'P' || document[2] != 'D' ||
            document[3] != 'F' || document[4] != '-') {
            call.reject("content_not_pdf");
            return;
        }

        String name = call.getString("name", "Document");
        boolean landscape = "landscape".equals(call.getString("orientation", "portrait"));

        File file;

        try {
            file = File.createTempFile("sheet-", ".pdf", getContext().getCacheDir());

            try (OutputStream out = new FileOutputStream(file)) {
                out.write(document);
            }
        } catch (IOException e) {
            call.reject("cache_write_failed", e);
            return;
        }

        emitLog("print → name=" + name + " bytes=" + document.length + " landscape=" + landscape);

        /* PrintManager.print() presents UI, so it belongs on the main thread. */

        getActivity().runOnUiThread(() -> {
            PrintManager manager = (PrintManager) getContext().getSystemService(Context.PRINT_SERVICE);

            if (manager == null) {
                file.delete();
                call.reject("no_print_service");
                return;
            }

            PdfDocumentAdapter adapter = new PdfDocumentAdapter(call, file, name);

            PrintAttributes attributes = new PrintAttributes.Builder()
                .setMediaSize(landscape
                    ? PrintAttributes.MediaSize.ISO_A4.asLandscape()
                    : PrintAttributes.MediaSize.ISO_A4.asPortrait())
                .build();

            try {
                adapter.setJob(manager.print(name, adapter, attributes));
            } catch (Exception e) {
                adapter.finish("print_failed", e);
            }
        });
    }

    @PluginMethod
    public void getCapabilities(PluginCall call) {
        JSObject result = new JSObject();

        /* Android's print framework always shows its own dialog and keeps no
           app-visible default printer, so both answers are no — and unlike iOS
           there is no pickPrinter() that could change them. */

        result.put("silent", false);
        result.put("default", false);
        call.resolve(result);
    }

    /*
        Serves the cached PDF to the print framework.

        The outcome the app cares about — did the user actually print? — is not
        something Android reports directly: by the time onFinish() runs the job
        has been handed to a print service and may still be queued. What IS
        reliable is that the framework only asks for the document (onWrite) once
        the user has confirmed; cancelling from the preview ends the session
        without a successful write. That, plus an explicitly cancelled job, is
        what distinguishes the two outcomes here.
    */
    private class PdfDocumentAdapter extends PrintDocumentAdapter {

        private final File file;
        private final String name;

        private PluginCall call;
        private PrintJob job;
        private boolean written = false;

        PdfDocumentAdapter(PluginCall call, File file, String name) {
            this.call = call;
            this.file = file;
            this.name = name;
        }

        void setJob(PrintJob job) {
            this.job = job;
        }

        @Override
        public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                             CancellationSignal cancellationSignal, LayoutResultCallback callback,
                             Bundle extras) {
            if (cancellationSignal.isCanceled()) {
                callback.onLayoutCancelled();
                return;
            }

            PrintDocumentInfo info = new PrintDocumentInfo.Builder(name + ".pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build();

            callback.onLayoutFinished(info, !newAttributes.equals(oldAttributes));
        }

        @Override
        public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
                            CancellationSignal cancellationSignal, WriteResultCallback callback) {
            try (InputStream in = new FileInputStream(file);
                 OutputStream out = new FileOutputStream(destination.getFileDescriptor())) {

                byte[] buffer = new byte[16 * 1024];
                int read;

                while ((read = in.read(buffer)) > 0) {
                    if (cancellationSignal.isCanceled()) {
                        callback.onWriteCancelled();
                        return;
                    }

                    out.write(buffer, 0, read);
                }

                written = true;
                callback.onWriteFinished(new PageRange[] { PageRange.ALL_PAGES });
            } catch (IOException e) {
                emitLog("onWrite failed: " + e.getMessage());
                callback.onWriteFailed(e.getMessage());
            }
        }

        @Override
        public void onFinish() {
            boolean cancelled = !written || (job != null && (job.isCancelled() || job.isFailed()));

            emitLog("onFinish ← written=" + written
                + " job=" + (job == null ? "none" : describe(job))
                + " outcome=" + (cancelled ? "cancelled" : "completed"));

            finish(cancelled ? "cancelled" : "completed", null);
        }

        /* Resolve or reject exactly once, and take the cache file with it. */
        void finish(String outcome, Exception error) {
            if (!file.delete()) {
                emitLog("could not delete " + file.getName());
            }

            if (call == null) {
                return;
            }

            PluginCall pending = call;
            call = null;

            if (error != null) {
                pending.reject(outcome, error);
                return;
            }

            JSObject result = new JSObject();
            result.put("outcome", outcome);
            pending.resolve(result);
        }

        private String describe(PrintJob job) {
            if (job.isCancelled()) return "cancelled";
            if (job.isFailed()) return "failed";
            if (job.isCompleted()) return "completed";
            if (job.isBlocked()) return "blocked";
            if (job.isStarted()) return "started";
            if (job.isQueued()) return "queued";
            return "unknown";
        }
    }
}
