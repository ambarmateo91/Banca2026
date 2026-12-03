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

## Compilar release (para entregar)

El APK de release va firmado con un keystore propio, no es depurable y no
incluye los avisos ni la autoprueba de diagnóstico.

1. Crea el keystore una sola vez (guárdalo fuera de Git):

```powershell
keytool -genkeypair -v -keystore bancalottery-release.jks `
  -alias bancalottery -keyalg RSA -keysize 2048 -validity 10000
```

2. Crea `android/keystore.properties` (está en `.gitignore`):

```properties
storeFile=bancalottery-release.jks
storePassword=TU_CONTRASENA
keyAlias=bancalottery
keyPassword=TU_CONTRASENA
```

3. Compila:

```powershell
cd android
.\gradlew.bat assembleRelease
```

El APK queda en `android/app/build/outputs/apk/release/app-release.apk`.

El release tiene una firma distinta al debug, así que para instalarlo en un
terminal que ya tiene el debug hay que desinstalarlo primero:

```powershell
adb uninstall com.bancalottery.app
adb install -r BancaLottery-SUNMI-release.apk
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

- `minSdk` es **23 (Android 6.0)** porque el V1s-G reporta SDK 23. Si se sube,
  la instalación falla con `INSTALL_FAILED_OLDER_SDK`.
- El orden de los métodos en `IWoyouService.aidl` es crítico: define los
  transaction codes del Binder. **No reordenar** sin actualizar el SDK.
- El ticket ESC/POS usa 32 columnas para 58 mm y 42 para 80 mm.
- `sendRAWData` recibe los bytes ESC/POS ya armados por el frontend.
- Si el servicio SUNMI no está enlazado al imprimir, el trabajo queda en cola y
  se envía al conectar.
- El puente elimina el comando de corte (`GS V`) porque el V1s no tiene
  cuchilla, y avanza papel con `lineWrap(4)` al terminar.
- El V1s **no soporta** `ESC t` (Windows-1252/CP850): devuelve
  `code=-2 "encoding is not support"`. Por eso el ticket se envía en **UTF-8**
  con `FS &` + `FS C 0xFF` (`0x1C 0x26 0x1C 0x43 0xFF`).
- Si llega un ticket del frontend antiguo (`ESC t 16` + texto Latin-1), el
  puente quita ese comando y convierte el texto a UTF-8 antes de imprimir.

## Diagnóstico por USB

Con el V1s conectado y la depuración USB activada:

```powershell
# Instalar
adb install -r BancaLottery-SUNMI.apk

# Abrir la app normalmente
adb shell am start -n com.bancalottery.app/.MainActivity

# Prueba de impresión (solo build debug): imprime un ticket corto
adb shell am start -n com.bancalottery.app/.MainActivity --es sunmiTest 1

# Ver el resultado del puente
adb logcat -s SunmiPrinterBridge:V
```

En una prueba correcta el Logcat muestra:

```
printBase64 request=selftest base64Len=...
Servicio SUNMI conectado, modelo=POS-V1S
sendRaw request=selftest bytes=...
onRunResult request=selftest success=true
lineWrap(4) enviado
```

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
