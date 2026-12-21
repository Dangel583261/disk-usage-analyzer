package com.tange.diskusage.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.tange.diskusage.core.DiskScanner;
import com.tange.diskusage.core.FileNode;
import com.tange.diskusage.core.ScanListener;
import com.tange.diskusage.core.ScanProgress;
import com.tange.diskusage.core.ScanRequest;
import com.tange.diskusage.core.ScanResult;
import com.tange.diskusage.util.FormatUtils;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.LookAndFeel;
import javax.swing.JMenu;
import javax.swing.JComponent;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/** Main application window: toolbar, tree, pie chart, status bar. */
public final class MainFrame extends JFrame {

    private final FileTreePanel treePanel = new FileTreePanel();
    private final PieChartPanel pieChartPanel = new PieChartPanel();
    private final JLabel statusLabel = new JLabel(" Ready — pick a folder or drive, then click Analyze.");
    private final JLabel selectedPathLabel = new JLabel();
    private final JProgressBar progressBar = new JProgressBar();
    private final JComboBox<String> driveCombo = new JComboBox<>();
    private final JButton browseButton = new JButton("Browse…");
    private final JButton analyzeButton = new JButton("Analyze");
    private final JButton refreshButton = new JButton("Refresh");
    private final JMenuItem refreshItem = new JMenuItem("Refresh");
    private final JButton cancelButton = new JButton("Cancel");
    private final JButton copyPathButton = new JButton("Copy Path");

    private volatile DiskScanner activeScanner;
    private Path selectedRoot;

    public MainFrame() {
        super("Disk Usage Analyzer");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(1020, 660);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(buildToolBar(), BorderLayout.NORTH);
        add(buildCenter(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
        setJMenuBar(buildMenuBar());

        browseButton.addActionListener(e -> browse());
        analyzeButton.addActionListener(e -> analyze());
        refreshButton.addActionListener(e -> refresh());
        refreshButton.setToolTipText("Rescan the selected folder and its subfolders");
        cancelButton.addActionListener(e -> {
            DiskScanner scanner = activeScanner;
            if (scanner != null) {
                scanner.cancel();
            }
        });

        // Selecting a folder in the tree switches the pie chart to its contents;
        // clicking a pie slice in turn selects that folder in the tree.
        treePanel.setOnSelect(this::onFolderSelected);
        pieChartPanel.setOnSelect(treePanel::selectAndReveal);

        populateDrives();
        setScanning(false);
    }

    private JComponent buildToolBar() {
        driveCombo.addActionListener(e -> {
            String selection = (String) driveCombo.getSelectedItem();
            if (selection != null) {
                setSelectedRoot(Path.of(selection));
            }
        });

        Dimension comboSize = new Dimension(280, driveCombo.getPreferredSize().height);
        driveCombo.setPreferredSize(comboSize);
        driveCombo.setMaximumSize(comboSize);

        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.X_AXIS));
        bar.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        bar.add(new JLabel(" Root: "));
        bar.add(driveCombo);
        bar.add(browseButton);
        bar.add(Box.createHorizontalStrut(8));
        bar.add(analyzeButton);
        bar.add(Box.createHorizontalStrut(4));
        bar.add(refreshButton);
        bar.add(Box.createHorizontalStrut(4));
        bar.add(cancelButton);
        bar.add(Box.createHorizontalGlue());
        selectedPathLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        selectedPathLabel.setMinimumSize(new Dimension(0, selectedPathLabel.getPreferredSize().height));
        bar.add(selectedPathLabel);
        bar.add(Box.createHorizontalStrut(4));
        copyPathButton.setEnabled(false);
        copyPathButton.setToolTipText("Copy the current folder's full path to the clipboard");
        copyPathButton.addActionListener(e -> copyCurrentPath());
        bar.add(copyPathButton);
        return bar;
    }

    private JComponent buildCenter() {
        JPanel center = new JPanel(new GridBagLayout());
        center.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.BOTH;
        g.weighty = 1;

        g.gridx = 0;
        g.gridy = 0;
        g.weightx = 1.0;
        center.add(treePanel, g);

        g.gridx = 1;
        g.gridy = 0;
        g.weightx = 1.1;
        center.add(pieChartPanel, g);
        return center;
    }

    private JComponent buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout(6, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        statusLabel.setHorizontalAlignment(SwingConstants.LEFT);
        bar.add(statusLabel, BorderLayout.CENTER);
        progressBar.setVisible(false);
        progressBar.setIndeterminate(false);
        progressBar.setStringPainted(true);
        progressBar.setMinimum(0);
        progressBar.setMaximum(100);
        progressBar.setValue(0);
        progressBar.setPreferredSize(new Dimension(180, 16));
        bar.add(progressBar, BorderLayout.EAST);
        return bar;
    }

    private JMenuBar buildMenuBar() {
        JMenuItem analyzeItem = new JMenuItem("Analyze…");
        analyzeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK));
        analyzeItem.addActionListener(e -> analyze());
        refreshItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0));
        refreshItem.addActionListener(e -> refresh());

        JMenuItem exitItem = new JMenuItem("Exit");
        exitItem.addActionListener(e -> dispose());

        JMenu fileMenu = new JMenu("File");
        fileMenu.add(analyzeItem);
        fileMenu.add(refreshItem);
        fileMenu.addSeparator();
        fileMenu.add(exitItem);

        JMenuItem darkItem = new JMenuItem("Dark theme");
        darkItem.addActionListener(e -> setTheme(new FlatDarkLaf()));
        JMenuItem lightItem = new JMenuItem("Light theme");
        lightItem.addActionListener(e -> setTheme(new FlatLightLaf()));

        JMenu viewMenu = new JMenu("View");
        viewMenu.add(darkItem);
        viewMenu.add(lightItem);

        JMenuItem aboutItem = new JMenuItem("About");
        aboutItem.addActionListener(e -> JOptionPane.showMessageDialog(this, """
                Disk Usage Analyzer 1.0

                Java 21 · Swing · FlatLaf
                Multithreaded directory scanner with sealed-type entry classification.
                """, "About", JOptionPane.INFORMATION_MESSAGE));

        JMenu helpMenu = new JMenu("Help");
        helpMenu.add(aboutItem);

        JMenuBar bar = new JMenuBar();
        bar.add(fileMenu);
        bar.add(viewMenu);
        bar.add(helpMenu);
        return bar;
    }

    private void populateDrives() {
        for (File root : File.listRoots()) {
            driveCombo.addItem(root.getAbsolutePath());
        }
        if (driveCombo.getItemCount() > 0) {
            driveCombo.setSelectedIndex(0);
            setSelectedRoot(Path.of(driveCombo.getItemAt(0)));
        }
    }

    private void setSelectedRoot(Path root) {
        selectedRoot = root.toAbsolutePath().normalize();
        driveCombo.setToolTipText(selectedRoot.toString());
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        Path current = selectedRoot;
        if (current != null && Files.isDirectory(current)) {
            chooser.setCurrentDirectory(current.toFile());
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path chosen = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            String item = chosen.toString();
            boolean found = false;
            for (int i = 0; i < driveCombo.getItemCount(); i++) {
                if (driveCombo.getItemAt(i).equals(item)) {
                    driveCombo.setSelectedIndex(i);
                    found = true;
                    break;
                }
            }
            if (!found) {
                driveCombo.addItem(item);
                driveCombo.setSelectedItem(item);
            }
            setSelectedRoot(chosen);
        }
    }

    private void analyze() {
        if (activeScanner != null) {
            return;
        }
        Path root = selectedRoot;
        if (root == null) {
            JOptionPane.showMessageDialog(this, "Pick a drive or browse for a folder to analyze.",
                    "No folder selected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        startScan(root, false);
    }

    private void refresh() {
        if (activeScanner != null || treePanel.root() == null) {
            return;
        }
        FileNode folder = treePanel.selectedFolder();
        startScan((folder == null ? treePanel.root() : folder).path(), true);
    }

    private void startScan(Path root, boolean refreshing) {
        boolean refreshSubtree = refreshing && !root.equals(treePanel.root().path());
        var request = new ScanRequest(root, ScanRequest.defaultThreads());
        DiskScanner scanner = new DiskScanner(request, uiListener(refreshing));
        activeScanner = scanner;
        setScanning(true);
        statusLabel.setText(refreshing ? "Refreshing…" : "Scanning…");

        Thread.ofPlatform().daemon().name("disk-scan").start(() -> runScan(scanner, root, refreshSubtree));
    }

    private void runScan(DiskScanner scanner, Path root, boolean refreshSubtree) {
        try {
            if (refreshSubtree) {
                var attrs = Files.readAttributes(root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attrs.isDirectory() || attrs.isOther()) {
                    throw new IOException("Folder is no longer a regular directory: " + root);
                }
            } else if (!Files.isDirectory(root)) {
                throw new IOException("Not a directory: " + root);
            }
            scanner.scan();
        } catch (IOException | RuntimeException e) {
            SwingUtilities.invokeLater(() -> {
                activeScanner = null;
                setScanning(false);
                if (refreshSubtree && e instanceof NoSuchFileException) {
                    FileNode displayedRoot = treePanel.root();
                    FileNode parent = displayedRoot.removeDescendant(root);
                    treePanel.setRoot(displayedRoot);
                    treePanel.selectAndReveal(parent);
                    statusLabel.setText("Folder no longer exists: " + root);
                    return;
                }
                statusLabel.setText("Scan failed");
                JOptionPane.showMessageDialog(this, e.getMessage(), "Scan failed", JOptionPane.ERROR_MESSAGE);
            });
        }
    }

    private ScanListener uiListener(boolean refreshing) {
        return new ScanListener() {
            /** Throttle UI repaints to one progress update per second. */
            private long lastUpdateMillis = -1;

            @Override
            public void onProgress(ScanProgress progress) {
                long elapsed = progress.elapsedMillis();
                if (lastUpdateMillis >= 0 && elapsed - lastUpdateMillis < 1000) {
                    return;
                }
                lastUpdateMillis = elapsed;
                SwingUtilities.invokeLater(() -> updateProgress(progress, refreshing));
            }

            @Override
            public void onCompleted(ScanResult result) {
                SwingUtilities.invokeLater(() -> {
                    activeScanner = null;
                    showResult(result, refreshing);
                    setScanning(false);
                });
            }
        };
    }

    private void onFolderSelected(FileNode node) {
        pieChartPanel.setData(node);
        pieChartPanel.setParentFolder(treePanel.selectedParentFolder());
        String fullPath = node.path() != null ? node.path().toString() : node.name();
        selectedPathLabel.setText(fullPath);
        selectedPathLabel.setToolTipText(fullPath);
        copyPathButton.setEnabled(node.path() != null);
        setTitle("Disk Usage Analyzer — " + fullPath);
    }

    private void copyCurrentPath() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(selectedPathLabel.getText()), null);
            statusLabel.setText("Path copied to clipboard");
        } catch (IllegalStateException e) {
            statusLabel.setText("Clipboard is busy. Try Copy Path again.");
        }
    }

    private void updateProgress(ScanProgress progress, boolean refreshing) {
        var s = progress.stats();
        statusLabel.setText(("%s… %d files · %s · %d folders · %d errors · %.0fs").formatted(
                refreshing ? "Refreshing" : "Scanning", s.files(), FormatUtils.bytes(s.bytes()), s.directories(), s.errors(),
                progress.elapsedMillis() / 1000.0));
        // Progress may dip briefly when a big folder reveals many new
        // subdirectories; keep the bar monotonic so it never moves backwards.
        progressBar.setValue(Math.max(progressBar.getValue(), progress.percentComplete()));
    }

    private void showResult(ScanResult result, boolean refreshing) {
        if (refreshing && result.cancelled()) {
            statusLabel.setText("Refresh cancelled");
            return;
        }

        FileNode root = result.root();
        if (refreshing && !treePanel.root().path().equals(root.path())) {
            root = treePanel.root();
            root.replaceDescendant(result.root());
        }
        treePanel.setRoot(root);
        treePanel.selectAndReveal(result.root());

        var s = result.stats();
        statusLabel.setText(("%s: %s total · %d files · %d folders · %d errors · %s").formatted(
                refreshing ? "Refreshed " + result.root().name() : "Done",
                FormatUtils.bytes(s.bytes()), s.files(), s.directories(), s.errors(),
                FormatUtils.duration(result.duration().toMillis())));
    }

    private void setScanning(boolean scanning) {
        analyzeButton.setEnabled(!scanning);
        boolean canRefresh = !scanning && treePanel.root() != null;
        refreshButton.setEnabled(canRefresh);
        refreshItem.setEnabled(canRefresh);
        cancelButton.setEnabled(scanning);
        browseButton.setEnabled(!scanning);
        driveCombo.setEnabled(!scanning);
        if (scanning) {
            progressBar.setValue(0);
        }
        progressBar.setVisible(scanning);
        progressBar.getParent().revalidate();
        progressBar.getParent().repaint();
    }

    private void setTheme(LookAndFeel laf) {
        try {
            UIManager.setLookAndFeel(laf);
            SwingUtilities.updateComponentTreeUI(this);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Theme change failed", JOptionPane.ERROR_MESSAGE);
        }
    }
}
