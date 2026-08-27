#import <Foundation/Foundation.h>
#import <Capacitor/Capacitor.h>

// Capacitor plugin bridge. Registration key "SheetPrinter" — the device role,
// not the package name: the package is @salonhub/capacitor-printer, the app
// slot it fills is the sheet printer.
CAP_PLUGIN(SheetPrinterPlugin, "SheetPrinter",
           CAP_PLUGIN_METHOD(print, CAPPluginReturnPromise);
           CAP_PLUGIN_METHOD(getCapabilities, CAPPluginReturnPromise);
)
