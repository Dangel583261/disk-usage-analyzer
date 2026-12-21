package com.tange.diskusage.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiskScannerTest {

    @TempDir
    Path root;

    @Test
    void includesAllDescendantsWhenWorkBranchesBelowTheRoot() throws IOException {
        var trunk = Files.createDirectory(root.resolve("trunk"));
        for (int i = 0; i < 32; i++) {
            var branch = Files.createDirectories(trunk.resolve("branch-" + i).resolve("nested"));
            Files.write(branch.resolve("file"), new byte[i + 1]);
        }
        Files.write(root.resolve("root-file"), new byte[3]);

        for (int threads : new int[]{1, 8}) {
            var result = new DiskScanner(ScanRequest.of(root, threads)).scan();

            assertEquals(65, result.stats().directories());
            assertEquals(33, result.stats().files());
            assertEquals(0, result.stats().errors());
            assertEquals(531, result.stats().bytes());
            assertEquals(531, result.root().totalSize());
            var trunkNode = result.root().sortedChildren().getFirst();
            assertEquals(528, trunkNode.totalSize());
            assertEquals(32, trunkNode.sortedChildren().getFirst().totalSize());
        }
    }

    @Test
    void honoursCancellationBeforeOpeningTheRoot() throws IOException {
        Files.write(root.resolve("file"), new byte[8]);
        var scanner = new DiskScanner(ScanRequest.of(root, 8));
        scanner.cancel();

        var result = scanner.scan();

        assertTrue(result.cancelled());
        assertEquals(0, result.stats().files());
        assertEquals(0, result.root().totalSize());
    }

    @Test
    void replacesOnlyTheRefreshedFolderAndUpdatesAncestorTotalsAndOrdering() throws IOException {
        var target = Files.createDirectories(root.resolve("parent").resolve("target"));
        var sibling = Files.createDirectory(root.resolve("sibling"));
        var oldFile = Files.write(target.resolve("old"), new byte[2]);
        var siblingFile = Files.write(sibling.resolve("file"), new byte[5]);
        var tree = new DiskScanner(ScanRequest.of(root)).scan().root();
        FileNode originalSibling = tree.sortedChildren().getFirst();
        assertEquals(7, tree.totalSize());

        Files.delete(oldFile);
        Files.write(target.resolve("new"), new byte[20]);
        Files.write(siblingFile, new byte[100]);
        var refreshed = new DiskScanner(ScanRequest.of(target)).scan().root();
        tree.replaceDescendant(refreshed);

        assertEquals(25, tree.totalSize());
        var parent = tree.sortedChildren().getFirst();
        assertEquals(20, parent.totalSize());
        assertSame(refreshed, parent.sortedChildren().getFirst());
        assertEquals("new", refreshed.sortedChildren().getFirst().name());
        assertSame(originalSibling, tree.sortedChildren().getLast());
        assertEquals(5, originalSibling.totalSize());
    }

    @Test
    void removingADeletedFolderUpdatesItsParentAndTheRoot() throws IOException {
        var target = Files.createDirectories(root.resolve("parent").resolve("target"));
        var removedFile = Files.write(target.resolve("file"), new byte[12]);
        Files.write(target.getParent().resolve("retained"), new byte[4]);
        Files.write(root.resolve("sibling"), new byte[8]);
        var tree = new DiskScanner(ScanRequest.of(root)).scan().root();
        var parent = tree.sortedChildren().getFirst();
        assertEquals(24, tree.totalSize());
        assertEquals(2, parent.sortedChildren().size());

        Files.delete(removedFile);
        Files.delete(target);
        assertSame(parent, tree.removeDescendant(target));

        assertEquals(12, tree.totalSize());
        assertEquals(4, parent.totalSize());
        assertEquals("sibling", tree.sortedChildren().getFirst().name());
        assertEquals(1, parent.sortedChildren().size());
        assertEquals("retained", parent.sortedChildren().getFirst().name());
    }
}
