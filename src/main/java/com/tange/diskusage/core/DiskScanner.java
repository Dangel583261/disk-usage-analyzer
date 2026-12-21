package com.tange.diskusage.core;

import com.tange.diskusage.core.FileNode.NodeType;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.EnumSet;
import java.util.concurrent.CountedCompleter;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.LongAdder;

/**
 * Multi-threaded directory scanner.
 *
 * <p>Walks the tree with a work-stealing pool. Symlinks and directory
 * junctions encountered during traversal are skipped, as are unreadable entries.
 *
 * <p>Instances are not reusable for concurrent scans; call {@link #scan()}
 * once.
 */
public final class DiskScanner {

    private static final long PROGRESS_INTERVAL_MILLIS = 150;

    private final ScanRequest request;
    private final ScanListener listener;
    private final boolean useWindowsListingAttributes;
    private final StatsCounter counters = new StatsCounter();
    private final LongAdder processedDirectories = new LongAdder();
    private volatile boolean cancelled;

    public DiskScanner(ScanRequest request) {
        this(request, null);
    }

    public DiskScanner(ScanRequest request, ScanListener listener) {
        this.request = request;
        this.listener = listener;
        useWindowsListingAttributes = request.root().getFileSystem() == FileSystems.getDefault()
                && FileSystems.getDefault().getSeparator().equals("\\");
    }

    /** Requests cooperative cancellation; running work stops at the next entry. */
    public void cancel() {
        cancelled = true;
    }

    public ScanResult scan() {
        long startNanos = System.nanoTime();
        var root = FileNode.of(displayName(request.root()), NodeType.DIRECTORY, request.root());
        try (var workers = new ForkJoinPool(request.threads())) {
            var scan = workers.submit(new DirectoryTask(null, root));
            while (true) {
                try {
                    scan.get(PROGRESS_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
                    fireProgress((System.nanoTime() - startNanos) / 1_000_000L);
                    break;
                } catch (TimeoutException e) {
                    fireProgress((System.nanoTime() - startNanos) / 1_000_000L);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Scan interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Scan failed", e.getCause());
        }

        var result = new ScanResult(
                root, counters.snapshot(), Duration.ofNanos(System.nanoTime() - startNanos), cancelled);
        fireCompleted(result);
        return result;
    }

    private void scanDirectory(DirectoryTask task) {
        try {
            if (useWindowsListingAttributes) {
                scanWindowsDirectory(task);
            } else {
                scanDirectoryStream(task);
            }
        } catch (IOException | DirectoryIteratorException e) {
            counters.errors.increment();
        }
    }

    private void scanDirectoryStream(DirectoryTask task) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(task.node.path())) {
            for (Path child : entries) {
                if (cancelled) {
                    return;
                }
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException e) {
                    counters.errors.increment();
                    continue;
                }
                visitEntry(task, child, attrs);
            }
        }
    }

    private void scanWindowsDirectory(DirectoryTask task) throws IOException {
        // A depth-one walk supplies attributes from the Windows directory listing
        // when available. Only our worker tasks descend into child directories.
        Files.walkFileTree(task.node.path(), EnumSet.noneOf(FileVisitOption.class), 1,
                new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs) {
                        if (cancelled) {
                            return FileVisitResult.TERMINATE;
                        }
                        // The directory may have become a junction since it was queued.
                        if (task.getCompleter() != null && attrs.isOther()) {
                            counters.skippedLinks.increment();
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
                        if (cancelled) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (path.equals(task.node.path())) {
                            // An explicitly selected root can be a directory symlink.
                            if (task.getCompleter() == null) {
                                scanDirectoryStream(task);
                            } else if (attrs.isSymbolicLink()) {
                                counters.skippedLinks.increment();
                            } else {
                                counters.errors.increment();
                            }
                        } else {
                            visitEntry(task, path, attrs);
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException error) {
                        counters.errors.increment();
                        return cancelled ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                    }
                });
    }

    private void visitEntry(DirectoryTask task, Path path, BasicFileAttributes attrs) {
        if (attrs.isSymbolicLink() || (attrs.isDirectory() && attrs.isOther())) {
            counters.skippedLinks.increment();
        } else if (attrs.isDirectory()) {
            var node = task.node.child(path.getFileName().toString(), NodeType.DIRECTORY, path);
            counters.directories.increment();
            task.addToPendingCount(1);
            new DirectoryTask(task, node).fork();
        } else if (attrs.isRegularFile()) {
            long size = attrs.size();
            task.node.child(path.getFileName().toString(), NodeType.FILE, path).addSize(size);
            counters.bytes.add(size);
            counters.files.increment();
        } else {
            counters.skippedSpecial.increment();
        }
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

    private static String displayName(Path root) {
        var name = root.getFileName();
        return name != null ? name.toString() : root.toString();
    }

    private final class DirectoryTask extends CountedCompleter<Void> {

        private final FileNode node;

        DirectoryTask(DirectoryTask parent, FileNode node) {
            super(parent);
            this.node = node;
        }

        @Override
        public void compute() {
            if (!cancelled) {
                scanDirectory(this);
                processedDirectories.increment();
            }
            tryComplete();
        }

        @Override
        public void onCompletion(CountedCompleter<?> caller) {
            // Both this task's enumeration and all child tasks have finished.
            node.addChildSizes();
        }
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
