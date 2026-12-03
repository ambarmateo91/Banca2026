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
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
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
            Log.d(TAG, "Servicio SUNMI conectado, modelo=" + printerModel);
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
        Log.d(TAG, "printBase64 request=" + id + " base64Len=" + (base64 == null ? 0 : base64.length()));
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

        if (BuildConfig.DEBUG) {
            mainHandler.post(() -> Toast.makeText(
                    context, "SUNMI: enviando " + data.length + " bytes", Toast.LENGTH_SHORT).show());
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

        final byte[] payload = stripCut(preparePayload(data));
        Log.d(TAG, "sendRaw request=" + requestId + " bytes=" + payload.length);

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
                Log.d(TAG, "onRunResult request=" + requestId + " success=" + isSuccess);
                if (!claim()) return;
                if (isSuccess) {
                    mainHandler.post(() -> feedPaper(service));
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
                Log.e(TAG, "onRaiseException request=" + requestId + " code=" + code + " msg=" + msg);
                if (!claim()) return;
                reportResult(requestId, false, msg != null ? msg : ("Error SUNMI " + code));
            }

            @Override
            public void onPrintResult(int code, String msg) {
                Log.d(TAG, "onPrintResult request=" + requestId + " code=" + code + " msg=" + msg);
                if (!claim()) return;
                if (code == 0) {
                    mainHandler.post(() -> feedPaper(service));
                    reportResult(requestId, true, "Ticket impreso en SUNMI");
                } else {
                    reportResult(requestId, false, msg != null ? msg : ("Error SUNMI " + code));
                }
            }
        };

        try {
            service.sendRAWData(payload, callback);
        } catch (RemoteException error) {
            reportResult(requestId, false, "Error de comunicación con la impresora SUNMI");
        }
    }

    /**
     * El V1s rechaza las páginas de códigos de un byte (Windows-1252, CP850).
     * Se envía en UTF-8 con FS & (0x1C 0x26) + FS C 0xFF (0x1C 0x43 0xFF).
     * Si el ticket viene del frontend antiguo (ESC t 16 + texto Latin-1), se
     * convierte el texto a UTF-8 para no perder ñ, tildes ni signos.
     */
    private static byte[] preparePayload(byte[] data) {
        byte[] withoutCodepage = new byte[data.length];
        int length = 0;
        boolean legacyLatin1 = false;
        for (int i = 0; i < data.length; i++) {
            if (i + 2 < data.length
                    && (data[i] & 0xFF) == 0x1B
                    && (data[i + 1] & 0xFF) == 0x74) {
                legacyLatin1 = true;
                i += 2;
                continue;
            }
            withoutCodepage[length++] = data[i];
        }
        byte[] body = Arrays.copyOf(withoutCodepage, length);
        if (legacyLatin1) {
            body = latin1ToUtf8(body);
        }
        if (containsUtf8Mode(body)) {
            return body;
        }
        return insertUtf8Mode(body);
    }

    /** Convierte bytes Latin-1 (0x80-0xFF) a UTF-8 sin tocar comandos ASCII. */
    private static byte[] latin1ToUtf8(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 16);
        for (byte value : data) {
            int b = value & 0xFF;
            if (b < 0x80) {
                out.write(b);
            } else {
                out.write(0xC0 | (b >> 6));
                out.write(0x80 | (b & 0x3F));
            }
        }
        return out.toByteArray();
    }

    private static boolean containsUtf8Mode(byte[] data) {
        for (int i = 0; i + 4 < data.length; i++) {
            if ((data[i] & 0xFF) == 0x1C
                    && (data[i + 1] & 0xFF) == 0x26
                    && (data[i + 2] & 0xFF) == 0x1C
                    && (data[i + 3] & 0xFF) == 0x43
                    && (data[i + 4] & 0xFF) == 0xFF) {
                return true;
            }
        }
        return false;
    }

    /** Inserta FS & + FS C 0xFF después de ESC @ (o al inicio). */
    private static byte[] insertUtf8Mode(byte[] data) {
        byte[] mode = { 0x1C, 0x26, 0x1C, 0x43, (byte) 0xFF };
        int offset = (data.length >= 2
                && (data[0] & 0xFF) == 0x1B
                && (data[1] & 0xFF) == 0x40) ? 2 : 0;
        byte[] out = new byte[data.length + mode.length];
        System.arraycopy(data, 0, out, 0, offset);
        System.arraycopy(mode, 0, out, offset, mode.length);
        System.arraycopy(data, offset, out, offset + mode.length, data.length - offset);
        return out;
    }

    /** Quita el comando de corte GS V al final: el V1s no tiene cuchilla. */
    private static byte[] stripCut(byte[] data) {
        int end = data.length;
        if (end >= 3
                && (data[end - 3] & 0xFF) == 0x1D
                && (data[end - 2] & 0xFF) == 0x56) {
            int mode = data[end - 1] & 0xFF;
            if (mode == 0 || mode == 1 || mode == 48 || mode == 49) {
                return Arrays.copyOf(data, end - 3);
            }
        }
        return data;
    }
    private void feedPaper(IWoyouService service) {
        if (service == null) return;
        try {
            service.lineWrap(4, new ICallback.Stub() {
                @Override public void onRunResult(boolean isSuccess) { }
                @Override public void onReturnString(String result) { }
                @Override public void onRaiseException(int code, String msg) { }
                @Override public void onPrintResult(int code, String msg) { }
            });
            Log.d(TAG, "lineWrap(4) enviado");
        } catch (RemoteException error) {
            Log.w(TAG, "lineWrap falló", error);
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
            if (BuildConfig.DEBUG) {
                Toast.makeText(context, safeMessage, Toast.LENGTH_SHORT).show();
            }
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
