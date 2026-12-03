FIRMA DE RELEASE - BANCA LOTTERY
================================

Archivos (NO subir a Git, ya estan en android/.gitignore):

  bancalottery-release.jks   -> keystore con la clave privada
  keystore.properties        -> contrasenas y alias que usa Gradle

Alias: bancalottery
La contrasena esta en keystore.properties (storePassword / keyPassword).

IMPORTANTE
----------
1. Haz una copia de seguridad de estos dos archivos en un lugar seguro
   (USB, gestor de contrasenas, nube privada). Si se pierden, no podras
   publicar actualizaciones que se instalen encima de la app ya instalada.
2. No compartas el keystore ni la contrasena.
3. No cambies el applicationId (com.bancalottery.app) en futuras versiones.

COMPILAR EL APK DE RELEASE
--------------------------
  cd android
  .\gradlew.bat assembleRelease

Salida:
  android/app/build/outputs/apk/release/app-release.apk

INSTALAR EN EL V1s
------------------
El APK de release tiene otra firma que el de debug, asi que hay que
desinstalar el debug primero (se borra la sesion y preferencias guardadas):

  adb uninstall com.bancalottery.app
  adb install -r BancaLottery-SUNMI-release.apk

VERIFICAR LA FIRMA
------------------
  apksigner verify --print-certs BancaLottery-SUNMI-release.apk
