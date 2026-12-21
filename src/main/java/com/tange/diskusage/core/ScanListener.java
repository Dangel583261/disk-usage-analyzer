package com.tange.diskusage.core;

/**
 * Callbacks for a running scan. Deliberately an open interface (not sealed):
 * callers are free to implement it.
 *
 * <p>Callbacks are invoked from scanner threads; implementations that touch
 * the UI must dispatch to the EDT themselves.
 */
public interface ScanListener {

    default void onProgress(ScanProgress progress) {
    }

    default void onCompleted(ScanResult result) {
    }

    default void onFailed(Throwable cause) {
    }
}
