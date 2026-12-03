package com.bancalottery.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.nio.charset.Charset;

/**
 * Contenedor WebView que carga el frontend React y expone el puente SUNMI
 * como window.SunmiPrinter.
 */
public class MainActivity extends Activity {

    private WebView webView;
    private SunmiPrinterBridge printerBridge;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        setContentView(webView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }

        webView.setWebViewClient(new WebViewClient());

        printerBridge = new SunmiPrinterBridge(this, webView);
        webView.addJavascriptInterface(printerBridge, "SunmiPrinter");

        webView.loadUrl(BuildConfig.WEB_APP_URL);

        runPrintSelfTestIfRequested(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        runPrintSelfTestIfRequested(intent);
    }

    /**
     * Prueba de impresión por USB, solo en compilaciones de depuración:
     *   adb shell am start -n com.bancalottery.app/.MainActivity --es sunmiTest 1
     * Imprime un ticket corto y deja el resultado en Logcat (SunmiPrinterBridge).
     */
    private void runPrintSelfTestIfRequested(Intent intent) {
        if (!BuildConfig.DEBUG || intent == null) return;
        if (!"1".equals(intent.getStringExtra("sunmiTest"))) return;

        Charset latin1 = Charset.forName("ISO-8859-1");
        Charset utf8 = Charset.forName("UTF-8");
        boolean useUtf8 = "1".equals(intent.getStringExtra("sunmiUtf8"));
        byte[] init = new byte[] {
                0x1B, 0x40,             // inicializar
                0x1B, 0x61, 0x01,       // centrar
                0x1D, 0x21, 0x11,       // doble ancho y alto
        };
        byte[] codepage = new byte[0];
        String cp = intent.getStringExtra("sunmiCp");
        if (cp != null && !"none".equals(cp)) {
            codepage = new byte[] { 0x1B, 0x74, (byte) Integer.parseInt(cp) };
        }
        byte[] utf8Mode = useUtf8
                ? new byte[] { 0x1C, 0x26, 0x1C, 0x43, (byte) 0xFF }
                : new byte[0];
        String body = "PRUEBA SUNMI V1s\n"
                + "NANDU: A E I O U\n"
                + "ÑANDÚ ÁÉÍÓÚ áéíóú ñ ¿¡\n"
                + "------------------------------\n"
                + "Si lee esto, la impresora\n"
                + "interna funciona.\n"
                + "\n\n\n"
                + "GRACIAS\n";
        byte[] text = body.getBytes(useUtf8 ? utf8 : latin1);
        byte[] cut = new byte[] { 0x1D, 0x56, 0x00 }; // se elimina en el puente

        byte[] full = new byte[init.length + codepage.length + utf8Mode.length
                + text.length + cut.length];
        int offset = 0;
        System.arraycopy(init, 0, full, offset, init.length);
        offset += init.length;
        System.arraycopy(codepage, 0, full, offset, codepage.length);
        offset += codepage.length;
        System.arraycopy(utf8Mode, 0, full, offset, utf8Mode.length);
        offset += utf8Mode.length;
        System.arraycopy(text, 0, full, offset, text.length);
        offset += text.length;
        System.arraycopy(cut, 0, full, offset, cut.length);

        String base64 = Base64.encodeToString(full, Base64.NO_WRAP);
        String label = useUtf8 ? "utf8" : ("cp" + (cp == null ? "default" : cp));
        printerBridge.printBase64(base64, "selftest-" + label);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (printerBridge != null) {
            printerBridge.destroy();
            printerBridge = null;
        }
        if (webView != null) {
            webView.removeJavascriptInterface("SunmiPrinter");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
