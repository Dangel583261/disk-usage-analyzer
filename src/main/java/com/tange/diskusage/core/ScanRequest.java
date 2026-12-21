package com.tange.diskusage.core;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Immutable description of what to scan.
 *
 * @param root    directory to scan; must exist and be a directory
 * @param threads number of worker threads used for the traversal
 */
public record ScanRequest(Path root, int threads) {

    public ScanRequest {
        if (root == null) {
            throw new IllegalArgumentException("root must not be null");
        }
        if (threads < 1 || threads > 64) {
            throw new IllegalArgumentException("threads must be in [1, 64]: " + threads);
        }
    }

    public static ScanRequest of(Path root) {
        return of(root, defaultThreads());
    }

    public static ScanRequest of(Path root, int threads) {
        var request = new ScanRequest(root.toAbsolutePath().normalize(), threads);
        if (!Files.isDirectory(request.root())) {
            throw new IllegalArgumentException("Not a directory: " + request.root());
        }
        return request;
    }

    public static int defaultThreads() {
        return Math.min(8, Math.max(2, Runtime.getRuntime().availableProcessors()));
    }
}
