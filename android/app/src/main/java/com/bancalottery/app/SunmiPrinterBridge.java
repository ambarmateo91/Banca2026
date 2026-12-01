package com.bancalottery.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import woyou.aidlservice.jiuiv5.ICallback;
import woyou.aidlservice.jiuiv5.IWoyouService;

/**
 * Puente JavaScript -> servicio de impresión SUNMI (woyou.aidlservice.jiuiv5).
 *
 * API expuesta a la web:
 *   window.SunmiPrinter.isAvailable()          -> boolean
 *   window.SunmiPrinter.getPrinterModel()      -> string
 *   window.SunmiPrinter.printBase64(b64, id)   -> void
 *
 * El resultado se devuelve llamando a:
 *   window.__sunmiPrintResult(id, success, message)
 */
public class SunmiPrinterBridge {

    private static final String TAG = "SunmiPrinterBridge";
    private static final String SERVICE_PACKAGE = "woyou.aidlservice.jiuiv5";
    private static final String SERVICE_ACTION = "woyou.aidlservice.jiuiv5.IWoyouService";

    private final Context context;
    private final WebView webView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<PendingPrint> pending = new ArrayList<>();

    private volatile IWoyouService printerService;
    private volatile boolean bound = false;
    private String printerModel = "SUNMI";

    private static final class PendingPrint {
        final byte[] data;
        final String requestId;

        PendingPrint(byte[] data, String requestId) {
            this.data = data;
            this.requestId = requestId;
        }
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            printerService = IWoyouService.Stub.asInterface(binder);
            bound = true;
            try {
                String model = printerService.getPrinterModal();
                if (model != null && !model.trim().isEmpty()) {
                    printerModel = model.trim();
                }
            } catch (RemoteException ignored) {
                // Se conserva el modelo por defecto.
            }
            flushPending();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            printerService = null;
            bound = false;
        }
    };

    public SunmiPrinterBridge(Context context, WebView webView) {
        this.context = context.getApplicationContext();
        this.webView = webView;
        bindToService();
    }

    private void bindToService() {
        if (bound || printerService != null) return;
        Intent intent = new Intent();
        intent.setPackage(SERVICE_PACKAGE);
        intent.setAction(SERVICE_ACTION);
        try {
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
        } catch (Exception error) {
            bound = false;
            Log.w(TAG, "No se pudo enlazar el servicio SUNMI", error);
        }
    }

    private boolean isServiceInstalled() {
        try {
            context.getPackageManager().getPackageInfo(SERVICE_PACKAGE, 0);
            return true;
        } catch (Exception error) {
            return false;
        }
    }

    @JavascriptInterface
    public boolean isAvailable() {
        return printerService != null || isServiceInstalled();
    }

    @JavascriptInterface
    public String getPrinterModel() {
        return printerModel;
    }

    @JavascriptInterface
    public void printBase64(String base64, String requestId) {
        final String id = requestId == null ? "" : requestId;
        if (base64 == null || base64.isEmpty()) {
            reportResult(id, false, "Datos de impresión vacíos");
            return;
        }

        final byte[] data;
        try {
            data = Base64.decode(base64, Base64.DEFAULT);
        } catch (Exception error) {
            reportResult(id, false, "Base64 inválido");
            return;
        }

        mainHandler.post(() -> {
            if (printerService == null) {
                bindToService();
                if (!bound && printerService == null) {
                    reportResult(id, false, "Servicio de impresión SUNMI no disponible");
                    return;
                }
                pending.add(new PendingPrint(data, id));
                return;
            }
            sendRaw(data, id);
        });
    }

    private void flushPending() {
        mainHandler.post(() -> {
            if (printerService == null) return;
            List<PendingPrint> copy = new ArrayList<>(pending);
            pending.clear();
            for (PendingPrint item : copy) {
                sendRaw(item.data, item.requestId);
            }
        });
    }

    private void sendRaw(byte[] data, String requestId) {
        final IWoyouService service = printerService;
        if (service == null) {
            reportResult(requestId, false, "Impresora SUNMI no conectada");
            return;
        }

        final boolean[] reported = { false };
        ICallback callback = new ICallback.Stub() {
            private boolean claim() {
                synchronized (reported) {
                    if (reported[0]) return false;
                    reported[0] = true;
                    return true;
                }
            }

            @Override
            public void onRunResult(boolean isSuccess) {
                if (!claim()) return;
                if (isSuccess) {
                    reportResult(requestId, true, "Ticket impreso en SUNMI");
                } else {
                    reportResult(requestId, false, "La impresora SUNMI rechazó el trabajo");
                }
            }

            @Override
            public void onReturnString(String result) {
                // No se usa para sendRAWData.
            }

            @Override
            public void onRaiseException(int code, String msg) {
                if (!claim()) return;
                reportResult(requestId, false, msg != null ? msg : ("Error SUNMI " + code));
            }

            @Override
            public void onPrintResult(int code, String msg) {
                if (!claim()) return;
                if (code == 0) {
                    reportResult(requestId, true, "Ticket impreso en SUNMI");
                } else {
                    reportResult(requestId, false, msg != null ? msg : ("Error SUNMI " + code));
                }
            }
        };

        try {
            service.sendRAWData(data, callback);
        } catch (RemoteException error) {
            reportResult(requestId, false, "Error de comunicación con la impresora SUNMI");
        }
    }

    private void reportResult(String requestId, boolean success, String message) {
        final String id = requestId == null ? "" : requestId;
        final String safeMessage = message == null ? "" : message;
        final String js = "window.__sunmiPrintResult("
                + JSONObject.quote(id) + ","
                + (success ? "true" : "false") + ","
                + JSONObject.quote(safeMessage) + ");";
        mainHandler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    public void destroy() {
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (Exception ignored) {
                // El servicio ya no estaba enlazado.
            }
            bound = false;
        }
        printerService = null;
        pending.clear();
    }
}
