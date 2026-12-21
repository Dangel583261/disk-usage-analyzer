package com.tange.diskusage.ui;

import com.tange.diskusage.core.FileNode;
import com.tange.diskusage.util.Explorer;
import com.tange.diskusage.util.FormatUtils;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreeModel;
import javax.swing.event.TreeModelListener;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tree of subdirectories ordered by size. Files are not listed here; they are
 * represented in the pie chart and the largest-files list. Double-click opens
 * the folder in Explorer.
 */
public final class FileTreePanel extends JPanel {

    private final JTree tree;
    private Consumer<FileNode> onSelect = node -> {
    };

    public FileTreePanel() {
        setLayout(new BorderLayout());
        setBorder(BorderFactory.createTitledBorder("Folders by size"));

        tree = new JTree(new EmptyTreeModel());
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new NodeCellRenderer());
        tree.addTreeSelectionListener(e -> {
            if (tree.getLastSelectedPathComponent() instanceof FileNode node) {
                onSelect.accept(node);
            }
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    if (tree.getLastSelectedPathComponent() instanceof FileNode node) {
                        Explorer.open(node.path());
                    }
                }
            }

            private void maybeShowPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int row = tree.getRowForLocation(e.getX(), e.getY());
                if (row < 0) {
                    return;
                }
                tree.setSelectionRow(row);
                if (tree.getLastSelectedPathComponent() instanceof FileNode node) {
                    showPopupMenu(node, e.getX(), e.getY());
                }
            }
        });

        add(new JScrollPane(tree), BorderLayout.CENTER);
    }

    public void setRoot(FileNode root) {
        tree.setModel(new FileNodeTreeModel(root));
        for (int row = 0; row < Math.min(2, tree.getRowCount()); row++) {
            tree.expandRow(row);
        }
        tree.scrollRowToVisible(0);
    }

    public FileNode root() {
        return (FileNode) tree.getModel().getRoot();
    }

    public FileNode selectedFolder() {
        return (FileNode) tree.getLastSelectedPathComponent();
    }

    public FileNode selectedParentFolder() {
        TreePath selection = tree.getSelectionPath();
        TreePath parent = selection == null ? null : selection.getParentPath();
        return parent == null ? null : (FileNode) parent.getLastPathComponent();
    }

    /** Called whenever a folder is selected in the tree. */
    public void setOnSelect(Consumer<FileNode> onSelect) {
        this.onSelect = onSelect;
    }

    /** Selects and reveals a node, expanding its ancestors as needed. */
    public void selectAndReveal(FileNode node) {
        if (node.path() == null) {
            return;
        }
        TreePath path = findPath(root(), node);
        if (path == null) {
            return;
        }
        // Expand every ancestor from the root down. Selecting a hidden path
        // alone leaves the tree looking unselected for deep nodes and does
        // not reveal the row.
        Object[] components = path.getPath();
        for (int i = 1; i < components.length; i++) {
            tree.expandPath(new TreePath(Arrays.copyOf(components, i + 1)));
        }
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private static TreePath findPath(FileNode parent, FileNode target) {
        if (parent == target) {
            return new TreePath(parent);
        }
        if (parent == null || !target.path().startsWith(parent.path())) {
            return null;
        }
        for (FileNode child : parent.sortedChildren()) {
            // The tree only contains directories; doing the same here also
            // means clicking a file slice is simply ignored.
            if (!child.isDirectory()) {
                continue;
            }
            TreePath sub = findPath(child, target);
            if (sub != null) {
                // Keep every intermediate component: previously only the
                // last component was kept, producing an invalid path for
                // anything more than one level below the root.
                TreePath path = new TreePath(parent);
                for (Object component : sub.getPath()) {
                    path = path.pathByAddingChild(component);
                }
                return path;
            }
        }
        return null;
    }

    private void showPopupMenu(FileNode node, int x, int y) {
        var menu = new JPopupMenu();
        var openItem = new JMenuItem("Open in Explorer");
        openItem.addActionListener(e -> Explorer.open(node.path()));
        menu.add(openItem);
        menu.show(tree, x, y);
    }

    // Swing uses model equality to decide whether to notify the tree UI.
    // A subtree refresh needs a distinct model even when it reuses the root.
    private static final class FileNodeTreeModel implements TreeModel {

        private final FileNode root;

        private FileNodeTreeModel(FileNode root) {
            this.root = root;
        }

        @Override
        public Object getRoot() {
            return root;
        }

        @Override
        public Object getChild(Object parent, int index) {
            return subdirectories(nodeAt(parent)).get(index);
        }

        @Override
        public int getChildCount(Object parent) {
            return subdirectories(nodeAt(parent)).size();
        }

        @Override
        public boolean isLeaf(Object node) {
            return subdirectories(nodeAt(node)).isEmpty();
        }

        @Override
        public int getIndexOfChild(Object parent, Object child) {
            return child instanceof FileNode node ? subdirectories(nodeAt(parent)).indexOf(node) : -1;
        }

        /** Only folders are shown in the tree; files live in the other views. */
        private static List<FileNode> subdirectories(FileNode parent) {
            return parent.sortedChildren().stream()
                    .filter(FileNode::isDirectory)
                    .toList();
        }

        @Override
        public void valueForPathChanged(TreePath path, Object newValue) {
            // Read-only tree.
        }

        @Override
        public void addTreeModelListener(TreeModelListener l) {
            // Read-only tree: no listeners are ever fired.
        }

        @Override
        public void removeTreeModelListener(TreeModelListener l) {
            // Read-only tree: nothing to remove.
        }

        private static FileNode nodeAt(Object node) {
            if (!(node instanceof FileNode fileNode)) {
                throw new IllegalStateException("Unexpected tree node: " + node);
            }
            return fileNode;
        }
    }

    private record EmptyTreeModel() implements TreeModel {

        @Override
        public Object getRoot() {
            return null;
        }

        @Override
        public Object getChild(Object parent, int index) {
            return null;
        }

        @Override
        public int getChildCount(Object parent) {
            return 0;
        }

        @Override
        public boolean isLeaf(Object node) {
            return true;
        }

        @Override
        public int getIndexOfChild(Object parent, Object child) {
            return -1;
        }

        @Override
        public void valueForPathChanged(TreePath path, Object newValue) {
        }

        @Override
        public void addTreeModelListener(TreeModelListener l) {
        }

        @Override
        public void removeTreeModelListener(TreeModelListener l) {
        }
    }

    private static final class NodeCellRenderer extends DefaultTreeCellRenderer {

        @Override
        public Component getTreeCellRendererComponent(
                JTree tree, Object value, boolean selected, boolean expanded,
                boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            if (value instanceof FileNode node) {
                setText(node.name() + "   " + FormatUtils.bytes(node.totalSize()));
                setToolTipText(node.path() == null ? node.name() : node.path().toString());
            } else if (value instanceof AbstractButton button) {
                button.setToolTipText(null);
            }
            return this;
        }
    }
}
