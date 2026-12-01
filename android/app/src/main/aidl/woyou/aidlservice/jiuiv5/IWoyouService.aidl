package woyou.aidlservice.jiuiv5;

import woyou.aidlservice.jiuiv5.ICallback;

/**
 * Interfaz mínima del servicio de impresión SUNMI (series P/V, incluido V1s W5920).
 *
 * IMPORTANTE: el orden de los métodos define los transaction codes del Binder.
 * No reordenar ni insertar métodos antes de sendRAWData, o la impresión fallará.
 */
interface IWoyouService {

    boolean postPrintData(String packageName, in byte[] data, int offset, int length);

    int getFirmwareStatus();

    String getServiceVersion();

    void printerInit(in ICallback callback);

    void printerSelfChecking(in ICallback callback);

    String getPrinterSerialNo();

    String getPrinterVersion();

    String getPrinterModal();

    void getPrintedLength(in ICallback callback);

    void lineWrap(int n, in ICallback callback);

    void sendRAWData(in byte[] data, in ICallback callback);
}
