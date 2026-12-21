package com.tange.diskusage.core;

/**
 * Progress update emitted periodically while a scan is running.
 *
 * @param stats                counters snapshot at this moment
 * @param elapsedMillis        wall-clock time since the scan started
 * @param cancelled            whether cancellation has been requested
 * @param processedDirectories number of directory tasks finished so far
 */
public record ScanProgress(
        ScanStats stats,
        long elapsedMillis,
        boolean cancelled,
        long processedDirectories) {

    /** Directories discovered so far, including the scan root. */
    public long discoveredDirectories() {
        return stats.directories() + 1;
    }

    /** Approximate completion in [0, 100] based on known directory work. */
    public int percentComplete() {
        long discovered = discoveredDirectories();
        if (discovered <= 0) {
            return 0;
        }
        return (int) Math.min(100, Math.round(processedDirectories * 100.0 / discovered));
    }
}
