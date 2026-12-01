# App Android para SUNMI V1s (W5920)

Contenedor **WebView** que carga el frontend React y expone la impresora térmica
interna del terminal a la web mediante un puente JavaScript.

## Qué incluye

- `MainActivity.java`: WebView a pantalla completa con la URL del frontend.
- `SunmiPrinterBridge.java`: puente `window.SunmiPrinter` contra el servicio
  `woyou.aidlservice.jiuiv5.IWoyouService` (SUNMI SDK, AIDL).
- `app/src/main/aidl/`: interfaz mínima del servicio, con `sendRAWData` en la
  misma posición que el SDK original de las series P/V.
- Ticket adaptado a **58 mm** desde el frontend (ESC/POS y HTML).

## API del puente

```js
window.SunmiPrinter.isAvailable();          // boolean
window.SunmiPrinter.getPrinterModel();      // "W5920" / "SUNMI"
window.SunmiPrinter.printBase64(base64, id);
```

El nativo responde:

```js
window.__sunmiPrintResult(id, success, message);
```

El frontend ya implementa esta conversación en `src/lib/escpos.ts`
(`isSunmiAvailable`, `printSunmi`, `dispatchPrint`).

## Requisitos

- Android Studio (Ladybug o superior) con JDK 17.
- SDK Android 34.
- Terminal SUNMI V1s (W5920) con el servicio de impresión SUNMI activo.

## Compilar

1. Abre la carpeta `android/` en Android Studio.
2. Espera la sincronización de Gradle (descargará Gradle 8.7 y el SDK 34).
3. Si Android Studio pide crear el Gradle wrapper, acepta.
4. Conecta el V1s por USB con **Depuración USB** activada.
5. Pulsa **Run ▶** o genera el APK con:

```powershell
cd android
.\gradlew.bat assembleDebug
```

El APK queda en:

```
android/app/build/outputs/apk/debug/app-debug.apk
```

Instalación manual:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Cambiar la URL del frontend

En `android/app/build.gradle`:

```groovy
buildConfigField "String", "WEB_APP_URL", "\"https://banca2026-2.onrender.com\""
```

Cambia la URL y vuelve a compilar.

## Cómo se usa desde el terminal

1. Abre la app **Banca Lottery** en el V1s.
2. Inicia sesión.
3. En el selector de impresión aparecerá **SUNMI (impresora interna)**.
4. El ancho de papel se pondrá en **58 mm** automáticamente.
5. Al vender un ticket se imprime directo en la térmica integrada.

En una PC normal el puente no existe, así que la opción SUNMI no aparece y se
mantienen los métodos actuales (Sistema, USB, Bluetooth).

## Notas técnicas

- El orden de los métodos en `IWoyouService.aidl` es crítico: define los
  transaction codes del Binder. **No reordenar** sin actualizar el SDK.
- El ticket ESC/POS usa 32 columnas para 58 mm y 42 para 80 mm.
- `sendRAWData` recibe los bytes ESC/POS ya armados por el frontend.
- Si el servicio SUNMI no está enlazado al imprimir, el trabajo queda en cola y
  se envía al conectar.

## Compatibilidad del WebView

El build del frontend incluye un **bundle legacy** (`@vitejs/plugin-legacy`,
objetivo Chrome 53) para que el JavaScript funcione en WebView antiguos.

La interfaz usa **Tailwind CSS 4**, que necesita un WebView moderno
(Chrome/Android System WebView 111 o superior). Si el V1s trae un WebView muy
antiguo:

1. Actualiza **Android System WebView** desde Play Store o desde el OTA de SUNMI.
2. Comprueba la versión abriendo `chrome://version` en el navegador del terminal.

Si no se puede actualizar, la impresión ESC/POS seguirá funcionando, pero la
interfaz puede verse sin estilos.
