package com.tange.diskusage.core;

import com.tange.diskusage.core.FileNode.NodeType;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

/**
 * Multi-threaded directory scanner.
 *
 * <p>Walks the tree with a work-stealing queue and several worker threads.
 * Symlinks and directory junctions are never followed, so cycles are
 * impossible; unreadable entries are counted as errors and skipped.
 *
 * <p>Instances are not reusable for concurrent scans; call {@link #scan()}
 * once.
 */
public final class DiskScanner {

    private static final long PROGRESS_INTERVAL_MILLIS = 150;

    private final ScanRequest request;
    private final ScanListener listener;
    private final StatsCounter counters = new StatsCounter();
    private final LongAdder processedDirectories = new LongAdder();
    private volatile boolean cancelled;

    public DiskScanner(ScanRequest request) {
        this(request, null);
    }

    public DiskScanner(ScanRequest request, ScanListener listener) {
        this.request = request;
        this.listener = listener;
    }

    /** Requests cooperative cancellation; running work stops at the next entry. */
    public void cancel() {
        cancelled = true;
    }

    public ScanResult scan() {
        long startNanos = System.nanoTime();
        var root = FileNode.of(displayName(request.root()), NodeType.DIRECTORY, request.root());
        var queue = new ConcurrentLinkedQueue<DirectoryTask>();
        queue.add(new DirectoryTask(request.root(), root));

        try (ExecutorService workers = Executors.newFixedThreadPool(request.threads(), this::newWorkerThread)) {
            var done = new CountDownLatch(request.threads());
            for (int i = 0; i < request.threads(); i++) {
                workers.submit(() -> {
                    try {
                        drainQueue(queue);
                    } finally {
                        done.countDown();
                    }
                });
            }

            boolean finished;
            do {
                finished = done.await(PROGRESS_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                fireProgress((System.nanoTime() - startNanos) / 1_000_000L);
            } while (!finished && !cancelled);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scan interrupted", e);
        }

        // Workers only attribute a file's size to its immediate parent; roll the
        // sizes up so every directory (including the root) reports its true total.
        rollUpSizes(root);

        var result = new ScanResult(
                root, counters.snapshot(), Duration.ofNanos(System.nanoTime() - startNanos), cancelled);
        fireCompleted(result);
        return result;
    }

    /**
     * Post-order pass that adds each directory's children totals into itself.
     * Runs single-threaded after the workers have finished, so the tree is
     * quiescent and no synchronization is needed.
     */
    private static void rollUpSizes(FileNode node) {
        for (FileNode child : node.childNodes()) {
            if (child.isDirectory()) {
                rollUpSizes(child);
            }
            node.addSize(child.totalSize());
        }
    }

    private void drainQueue(ConcurrentLinkedQueue<DirectoryTask> queue) {
        DirectoryTask task;
        while (!cancelled && (task = queue.poll()) != null) {
            scanDirectory(task, queue);
            processedDirectories.increment();
        }
    }

    private void scanDirectory(DirectoryTask task, ConcurrentLinkedQueue<DirectoryTask> queue) {
        // No entry filter here: classify() already reads attributes with
        // NOFOLLOW_LINKS and rejects symlinks/junctions. Filtering in the
        // stream too would cost a redundant stat syscall for every entry.
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(task.directory())) {
            for (Path child : entries) {
                if (cancelled) {
                    return;
                }
                var name = child.getFileName().toString();
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException e) {
                    counters.errors.increment();
                    continue;
                }

                switch (classify(attrs)) {
                    case LinkKind ignored -> counters.skippedLinks.increment();
                    case DirectoryKind ignored -> {
                        var node = task.node().child(name, NodeType.DIRECTORY, child);
                        counters.directories.increment();
                        queue.add(new DirectoryTask(child, node));
                    }
                    case FileKind k -> {
                        // Size is attributed to the file node only; rollUpSizes()
                        // propagates it to every ancestor directory afterwards.
                        task.node().child(name, NodeType.FILE, child).addSize(k.size());
                        counters.bytes.add(k.size());
                        counters.files.increment();
                    }
                    case SpecialKind ignored -> counters.skippedSpecial.increment();
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            // Access denied, disappeared directory, or an I/O failure while
            // iterating the directory stream.
            counters.errors.increment();
        }
    }

    // --- entry classification (sealed hierarchy + exhaustive switch) ---

    private sealed interface EntryKind permits LinkKind, DirectoryKind, FileKind, SpecialKind {
    }

    private record LinkKind() implements EntryKind {
    }

    private record DirectoryKind() implements EntryKind {
    }

    private record FileKind(long size) implements EntryKind {
    }

    private record SpecialKind() implements EntryKind {
    }

    private static EntryKind classify(BasicFileAttributes attrs) {
        if (attrs.isSymbolicLink()) {
            return new LinkKind();
        }
        if (attrs.isDirectory()) {
            // Windows junctions/mount points are reparse-point directories:
            // NIO reports them with isDirectory() and isOther() both true.
            // Treat them as links so they are never descended into (which
            // would risk cycles). This uses the already-read attributes and
            // avoids an extra metadata syscall per directory.
            return attrs.isOther() ? new LinkKind() : new DirectoryKind();
        }
        if (attrs.isRegularFile()) {
            return new FileKind(attrs.size());
        }
        return new SpecialKind();
    }

    private void fireProgress(long elapsedMillis) {
        var l = listener;
        if (l != null) {
            l.onProgress(new ScanProgress(
                    counters.snapshot(), elapsedMillis, cancelled, processedDirectories.sum()));
        }
    }

    private void fireCompleted(ScanResult result) {
        var l = listener;
        if (l != null) {
            l.onCompleted(result);
        }
    }

    private Thread newWorkerThread(Runnable runnable) {
        var thread = new Thread(runnable, "disk-scan-worker");
        thread.setDaemon(true);
        return thread;
    }

    private static String displayName(Path root) {
        var name = root.getFileName();
        return name != null ? name.toString() : root.toString();
    }

    private record DirectoryTask(Path directory, FileNode node) {
    }

    private static final class StatsCounter {

        // LongAdder avoids cache-line contention between workers; snapshots
        // are only taken every progress tick and once at the end.
        private final LongAdder bytes = new LongAdder();
        private final LongAdder files = new LongAdder();
        private final LongAdder directories = new LongAdder();
        private final LongAdder errors = new LongAdder();
        private final LongAdder skippedLinks = new LongAdder();
        private final LongAdder skippedSpecial = new LongAdder();

        ScanStats snapshot() {
            return new ScanStats(
                    bytes.sum(), files.sum(), directories.sum(), errors.sum(),
                    skippedLinks.sum(), skippedSpecial.sum());
        }
    }
}
