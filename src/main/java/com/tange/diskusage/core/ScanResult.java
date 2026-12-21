package com.tange.diskusage.core;

import java.time.Duration;

/**
 * Outcome of a completed scan.
 *
 * @param root       root of the scanned tree
 * @param stats      aggregate counters
 * @param duration   wall-clock scan duration
 * @param cancelled  whether the scan was cancelled (partial result)
 */
public record ScanResult(
        FileNode root,
        ScanStats stats,
        Duration duration,
        boolean cancelled) {
}
