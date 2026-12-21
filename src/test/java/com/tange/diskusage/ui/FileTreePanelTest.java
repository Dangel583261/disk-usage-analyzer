package com.tange.diskusage.ui;

import com.tange.diskusage.core.DiskScanner;
import com.tange.diskusage.core.FileNode;
import com.tange.diskusage.core.ScanRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileTreePanelTest {

    @TempDir
    Path root;

    @Test
    void chartCanNavigateUpFromAnEmptyFolderToTheScanRoot() throws Exception {
        var nested = Files.createDirectories(root.resolve("parent").resolve("empty"));
        var scannedRoot = new DiskScanner(ScanRequest.of(root)).scan().root();
        var parent = scannedRoot.sortedChildren().getFirst();
        var empty = parent.sortedChildren().getFirst();
        assertEquals(nested, empty.path());

        SwingUtilities.invokeAndWait(() -> {
            var tree = new FileTreePanel();
            var chart = new PieChartPanel();
            chart.setOnSelect(tree::selectAndReveal);
            tree.setOnSelect(folder -> {
                chart.setData(folder);
                chart.setParentFolder(tree.selectedParentFolder());
            });
            var navigation = (JPanel) chart.getComponent(0);
            var up = (JButton) navigation.getComponent(0);

            assertFalse(up.isEnabled());
            tree.setRoot(scannedRoot);
            tree.selectAndReveal(empty);
            assertTrue(up.isEnabled());
            up.doClick(0);
            assertSame(parent, tree.selectedFolder());
            up.doClick(0);
            assertSame(scannedRoot, tree.selectedFolder());
            assertFalse(up.isEnabled());
        });
    }

    @Test
    void subtreeRefreshDropsDeletedEntriesFromTheVisibleTreeAndSelection() throws Exception {
        var target = Files.createDirectory(root.resolve("target"));
        var deletedFolder = Files.createDirectory(target.resolve("deleted-folder"));
        var deletedFile = Files.write(target.resolve("deleted-file"), new byte[8]);
        Files.write(target.resolve("retained-file"), new byte[4]);
        var displayedRoot = new DiskScanner(ScanRequest.of(root)).scan().root();
        var originalTarget = displayedRoot.sortedChildren().getFirst();

        Files.delete(deletedFolder);
        Files.delete(deletedFile);
        var refreshedTarget = new DiskScanner(ScanRequest.of(target)).scan().root();

        SwingUtilities.invokeAndWait(() -> {
            var panel = new FileTreePanel();
            var scrollPane = (JScrollPane) panel.getComponent(0);
            var tree = (JTree) scrollPane.getViewport().getView();
            panel.setRoot(displayedRoot);
            panel.selectAndReveal(originalTarget);
            assertEquals(3, tree.getRowCount());

            displayedRoot.replaceDescendant(refreshedTarget);
            panel.setRoot(displayedRoot);
            panel.selectAndReveal(refreshedTarget);

            assertEquals(2, tree.getRowCount());
            assertSame(refreshedTarget, tree.getPathForRow(1).getLastPathComponent());
            assertSame(refreshedTarget, panel.selectedFolder());
            assertEquals(List.of("retained-file"),
                    panel.selectedFolder().sortedChildren().stream().map(FileNode::name).toList());
        });
    }
}
