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
 * touched by one thread at a time. After scanning, the UI owns the tree and
 * can replace a subtree with the result of a refresh.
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
    private Map<String, FileNode> children;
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
        if (children == null) {
            children = new HashMap<>();
        }
        return children.computeIfAbsent(name, k -> new FileNode(k, type, path));
    }

    public void addSize(long bytes) {
        size += bytes;
    }

    // Called after this directory and its descendants have finished scanning.
    void addChildSizes() {
        if (children != null) {
            for (FileNode child : children.values()) {
                size += child.size;
            }
        }
    }

    /**
     * Replaces an existing descendant with a completed scan and updates the
     * sizes and sort order of its ancestors. Call from the tree's owning thread.
     */
    public void replaceDescendant(FileNode replacement) {
        updateDescendant(replacement.path, replacement);
    }

    /** Removes a missing descendant and returns its parent for selection. */
    public FileNode removeDescendant(Path descendant) {
        return updateDescendant(descendant, null);
    }

    private FileNode updateDescendant(Path descendant, FileNode replacement) {
        if (path.equals(descendant) || !descendant.startsWith(path)) {
            throw new IllegalArgumentException("Expected a descendant of " + path);
        }

        var ancestors = new ArrayList<FileNode>();
        FileNode current = this;
        for (Path component : path.relativize(descendant)) {
            ancestors.add(current);
            current = current.children == null ? null : current.children.get(component.toString());
            if (current == null) {
                throw new IllegalArgumentException("Missing descendant: " + descendant);
            }
        }

        var parent = ancestors.getLast();
        long difference = -current.size;
        if (replacement == null) {
            parent.children.remove(current.name);
        } else {
            parent.children.put(current.name, replacement);
            difference += replacement.size;
        }
        for (FileNode ancestor : ancestors) {
            ancestor.size += difference;
            ancestor.sortedChildren = null;
        }
        return parent;
    }

    public String name() {
        return name;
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

    /**
     * Children sorted by size descending, then name ascending.
     * Call only after the scan has completed.
     */
    public List<FileNode> sortedChildren() {
        if (children == null) {
            return List.of();
        }
        var cached = sortedChildren;
        if (cached == null) {
            var sorted = new ArrayList<>(children.values());
            sorted.sort(BY_SIZE_DESC_THEN_NAME);
            cached = sortedChildren = List.copyOf(sorted);
        }
        return cached;
    }
}
