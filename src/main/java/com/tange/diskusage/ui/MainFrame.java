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
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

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
    private final JButton cancelButton = new JButton("Cancel");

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
        cancelButton.addActionListener(e -> {
            DiskScanner scanner = activeScanner;
            if (scanner != null) {
                scanner.cancel();
            }
        });

        // Selecting a folder in the tree switches the pie chart to its contents;
        // clicking a pie slice in turn selects that folder in the tree.
        treePanel.setOnSelect(this::onFolderSelected);
        pieChartPanel.setOnSelect(node -> treePanel.selectAndReveal(node));

        populateDrives();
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
        bar.add(cancelButton);
        bar.add(Box.createHorizontalGlue());
        selectedPathLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        selectedPathLabel.setMinimumSize(new Dimension(0, selectedPathLabel.getPreferredSize().height));
        bar.add(selectedPathLabel);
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

        JMenuItem exitItem = new JMenuItem("Exit");
        exitItem.addActionListener(e -> dispose());

        JMenu fileMenu = new JMenu("File");
        fileMenu.add(analyzeItem);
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
            setSelectedRoot(Path.of((String) driveCombo.getSelectedItem()));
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
        ScanRequest request;
        try {
            request = ScanRequest.of(root);
        } catch (RuntimeException e) {
            JOptionPane.showMessageDialog(this, e.getMessage(), "Invalid path", JOptionPane.ERROR_MESSAGE);
            return;
        }

        DiskScanner scanner = new DiskScanner(request, uiListener());
        activeScanner = scanner;
        setScanning(true);
        statusLabel.setText("Scanning…");

        Thread thread = new Thread(() -> {
            try {
                scanner.scan();
            } catch (RuntimeException e) {
                SwingUtilities.invokeLater(() -> {
                    activeScanner = null;
                    setScanning(false);
                    statusLabel.setText("Scan failed");
                    JOptionPane.showMessageDialog(this, e.getMessage(), "Scan failed", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "disk-scan");
        thread.setDaemon(true);
        thread.start();
    }

    private ScanListener uiListener() {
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
                SwingUtilities.invokeLater(() -> updateProgress(progress));
            }

            @Override
            public void onCompleted(ScanResult result) {
                SwingUtilities.invokeLater(() -> {
                    activeScanner = null;
                    setScanning(false);
                    showResult(result);
                });
            }
        };
    }

    private void onFolderSelected(FileNode node) {
        pieChartPanel.setData(node);
        String fullPath = node.path() != null ? node.path().toString() : node.name();
        selectedPathLabel.setText(fullPath);
        selectedPathLabel.setToolTipText(fullPath);
        setTitle("Disk Usage Analyzer — " + fullPath);
    }

    private void updateProgress(ScanProgress progress) {
        var s = progress.stats();
        statusLabel.setText(("Scanning… %d files · %s · %d folders · %d errors · %.0fs").formatted(
                s.files(), FormatUtils.bytes(s.bytes()), s.directories(), s.errors(),
                progress.elapsedMillis() / 1000.0));
        // Progress may dip briefly when a big folder reveals many new
        // subdirectories; keep the bar monotonic so it never moves backwards.
        progressBar.setValue(Math.max(progressBar.getValue(), progress.percentComplete()));
    }

    private void showResult(ScanResult result) {
        treePanel.setRoot(result.root());
        onFolderSelected(result.root());

        var s = result.stats();
        statusLabel.setText(("Done: %s total · %d files · %d folders · %d errors · %s").formatted(
                FormatUtils.bytes(s.bytes()), s.files(), s.directories(), s.errors(),
                FormatUtils.duration(result.duration().toMillis())));
    }

    private void setScanning(boolean scanning) {
        analyzeButton.setEnabled(!scanning);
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
