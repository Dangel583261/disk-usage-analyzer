package com.tange.diskusage.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Node in the file tree produced by a scan.
 *
 * <p>Mutable while scanning. Each directory node is owned by the single
 * worker that scans its directory, so its children map and size are only
 * touched by one thread at a time. The tree becomes read-only once all scan
 * workers have finished (the scanner joins them before rolling up sizes).
 */
public final class FileNode {

    public enum NodeType {
        FILE, DIRECTORY
    }

    private static final Comparator<FileNode> BY_SIZE_DESC_THEN_NAME =
            Comparator.comparingLong(FileNode::totalSize).reversed()
                    .thenComparing(FileNode::name, String.CASE_INSENSITIVE_ORDER);

    private final String name;
    private final NodeType type;
    private final Path path;
    private long size;
    private final Map<String, FileNode> children = new HashMap<>();
    private volatile List<FileNode> sortedChildren;

    private FileNode(String name, NodeType type, Path path) {
        this.name = name;
        this.type = type;
        this.path = path;
    }

    public static FileNode of(String name, NodeType type, Path path) {
        return new FileNode(name, type, path);
    }

    public FileNode child(String name, NodeType type, Path path) {
        return children.computeIfAbsent(name, k -> new FileNode(k, type, path));
    }

    public void addSize(long bytes) {
        size += bytes;
    }

    public String name() {
        return name;
    }

    public NodeType type() {
        return type;
    }

    public Path path() {
        return path;
    }

    public boolean isDirectory() {
        return type == NodeType.DIRECTORY;
    }

    public long totalSize() {
        return size;
    }

    public List<FileNode> childNodes() {
        return List.copyOf(children.values());
    }

    /**
     * Children sorted by size descending, then name ascending.
     * Call only after the scan has completed.
     */
    public List<FileNode> sortedChildren() {
        var cached = sortedChildren;
        if (cached == null) {
            var sorted = new ArrayList<>(children.values());
            sorted.sort(BY_SIZE_DESC_THEN_NAME);
            cached = sortedChildren = List.copyOf(sorted);
        }
        return cached;
    }
}
