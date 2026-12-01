package woyou.aidlservice.jiuiv5;

/** Callback de resultados del servicio de impresión SUNMI. */
interface ICallback {

    oneway void onRunResult(boolean isSuccess);

    oneway void onReturnString(String result);

    oneway void onRaiseException(int code, String msg);

    oneway void onPrintResult(int code, String msg);
}
