package com.tange.diskusage.ui;

import com.tange.diskusage.core.FileNode;
import com.tange.diskusage.core.FileNode.NodeType;
import com.tange.diskusage.util.FormatUtils;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartMouseEvent;
import org.jfree.chart.ChartMouseListener;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.entity.ChartEntity;
import org.jfree.chart.entity.PieSectionEntity;
import org.jfree.chart.labels.PieSectionLabelGenerator;
import org.jfree.chart.plot.PiePlot;
import org.jfree.data.general.DefaultPieDataset;
import org.jfree.data.general.PieDataset;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.TitledBorder;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Font;
import java.text.AttributedString;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Pie chart of the entries inside the selected folder, rendered by JFreeChart.
 *
 * <p>The chart is theme-aware: background and text colors follow the current
 * look and feel, and update when the user switches between dark and light.
 * Clicking a slice selects the corresponding folder; hovering shows a
 * tooltip with the size and percentage.
 */
public final class PieChartPanel extends JPanel {

    private static final Color[] PALETTE = {
            new Color(86, 156, 214), new Color(209, 113, 84), new Color(151, 189, 107),
            new Color(214, 165, 86), new Color(197, 129, 197), new Color(107, 189, 189),
            new Color(189, 143, 107), new Color(129, 129, 197), new Color(214, 129, 143),
            new Color(143, 214, 129), new Color(197, 197, 129),
    };
    private static final Color OTHER_COLOR = new Color(132, 132, 132);

    /** At most this many individual entries get their own slice and label. */
    private static final int MAX_NAMED_SLICES = 6;
    /** Entries smaller than this share are folded into "Other". */
    private static final double MIN_NAMED_SHARE = 0.015;
    /** Don't add an "Other" slice for a negligible remainder. */
    private static final double MIN_OTHER_SHARE = 0.005;

    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final JButton upButton = new JButton("Up");
    private final TitledBorder titleBorder = BorderFactory.createTitledBorder("Top-level distribution");
    private final ChartPanel chartPanel;
    private final PiePlot<String> plot;

    /** Dataset key (unique slice label) to the node it represents. */
    private final Map<String, FileNode> nodesByKey = new LinkedHashMap<>();
    private long total;
    private FileNode parentFolder;
    private Consumer<FileNode> onSelect = node -> {
    };

    public PieChartPanel() {
        setLayout(new BorderLayout());
        setBorder(titleBorder);

        upButton.setToolTipText("Go to parent folder");
        upButton.setEnabled(false);
        upButton.addActionListener(e -> onSelect.accept(parentFolder));
        var navigation = new JPanel(new BorderLayout());
        navigation.add(upButton, BorderLayout.LINE_START);
        add(navigation, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);

        var initialDataset = new DefaultPieDataset<String>();
        // No bottom legend: slices are labelled directly and hover shows details.
        var chart = ChartFactory.createPieChart(null, initialDataset, false, true, false);
        // The factory builds the plot from the String-keyed dataset above,
        // but getPlot() exposes only the non-generic base type.
        @SuppressWarnings("unchecked")
        var piePlot = (PiePlot<String>) chart.getPlot();
        plot = piePlot;
        plot.setLabelGenerator(new DiskUsageLabelGenerator());
        // Flat, theme-consistent look: no label box, border or shadow, and no
        // drop shadow behind the pie. The label shadow paint is drawn without a
        // null check, so it gets a fully transparent color rather than null.
        plot.setLabelBackgroundPaint(null);
        plot.setLabelOutlinePaint(null);
        plot.setLabelShadowPaint(new Color(0, 0, 0, 0));
        plot.setShadowPaint(null);
        chartPanel = new ChartPanel(chart);
        chartPanel.setMouseWheelEnabled(false);
        content.add(chartPanel, "chart");

        content.add(new JLabel("No data to display", SwingConstants.CENTER), "empty");

        chartPanel.addChartMouseListener(new ChartMouseListener() {
            @Override
            public void chartMouseClicked(ChartMouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e.getTrigger())) {
                    FileNode node = nodeFor(e.getEntity());
                    if (node != null) {
                        onSelect.accept(node);
                    }
                }
            }

            @Override
            public void chartMouseMoved(ChartMouseEvent e) {
                FileNode node = nodeFor(e.getEntity());
                chartPanel.setToolTipText(node == null ? null : describe(node));
            }
        });

        // Re-apply colors whenever the panel is repainted by a theme switch
        // (UIManager.setLookAndFeel + updateComponentTreeUI fires "ui"), or
        // when its background/foreground colors change.
        addPropertyChangeListener(evt -> {
            if (evt.getPropertyName().equals("ui")
                    || evt.getPropertyName().equals("background")
                    || evt.getPropertyName().equals("foreground")) {
                applyTheme();
            }
        });
        applyTheme();
        cards.show(content, "empty");
    }

    public void setParentFolder(FileNode parentFolder) {
        this.parentFolder = parentFolder;
        upButton.setEnabled(parentFolder != null);
    }

    /** Shows the direct contents of {@code directory} and updates the title. */
    public void setData(FileNode directory) {
        titleBorder.setTitle("Contents of " + directory.name());
        setData(directory.sortedChildren());
        repaint();
    }

    public void setData(List<FileNode> topFolders) {
        nodesByKey.clear();
        var dataset = new DefaultPieDataset<String>();

        // Drop empty entries and sort largest first so the chart stays stable
        // regardless of the order the caller provides.
        List<FileNode> sorted = topFolders.stream()
                .filter(node -> node.totalSize() > 0)
                .sorted(Comparator.comparingLong(FileNode::totalSize).reversed())
                .toList();
        long grandTotal = sorted.stream().mapToLong(FileNode::totalSize).sum();
        if (sorted.isEmpty()) {
            total = 0;
            plot.setDataset(dataset);
            cards.show(content, "empty");
            return;
        }

        // If even the largest entry is below the threshold (e.g. a drive with
        // dozens of equally sized folders), show the top entries anyway.
        boolean evenlySpread = (double) sorted.getFirst().totalSize() / grandTotal < MIN_NAMED_SHARE;

        long shownTotal = 0;
        long otherTotal = 0;
        int namedCount = 0;
        for (var node : sorted) {
            double share = (double) node.totalSize() / grandTotal;
            boolean named = namedCount < MAX_NAMED_SLICES && (evenlySpread || share >= MIN_NAMED_SHARE);
            if (named) {
                String key = uniqueKey(node.name());
                nodesByKey.put(key, node);
                dataset.setValue(key, (double) node.totalSize());
                plot.setSectionPaint(key, PALETTE[namedCount % PALETTE.length]);
                shownTotal += node.totalSize();
                namedCount++;
            } else {
                // Fold the long tail of tiny entries into a single slice so the
                // chart doesn't sprout a cluttered pile of 0.0% callouts.
                otherTotal += node.totalSize();
            }
        }
        if (otherTotal > 0 && (double) otherTotal / grandTotal >= MIN_OTHER_SHARE) {
            var other = FileNode.of("Other", NodeType.DIRECTORY, null);
            other.addSize(otherTotal);
            String key = uniqueKey(other.name());
            nodesByKey.put(key, other);
            dataset.setValue(key, (double) otherTotal);
            plot.setSectionPaint(key, OTHER_COLOR);
            shownTotal += otherTotal;
        }

        // Percentages are relative to what the chart actually draws, so they
        // always add up to 100%.
        total = shownTotal;
        plot.setDataset(dataset);
        if (dataset.getItemCount() == 0) {
            cards.show(content, "empty");
        } else {
            cards.show(content, "chart");
        }
    }

    public void setOnSelect(Consumer<FileNode> onSelect) {
        this.onSelect = onSelect;
    }

    /** Dataset keys must be unique so slices map back to their nodes cleanly. */
    private String uniqueKey(String name) {
        if (!nodesByKey.containsKey(name)) {
            return name;
        }
        int n = 2;
        while (nodesByKey.containsKey(name + " (" + n + ")")) {
            n++;
        }
        return name + " (" + n + ")";
    }

    private FileNode nodeFor(ChartEntity entity) {
        if (entity instanceof PieSectionEntity section && section.getSectionKey() instanceof String key) {
            return nodesByKey.get(key);
        }
        return null;
    }

    private String describe(FileNode node) {
        return node.name() + "  —  " + FormatUtils.bytes(node.totalSize())
                + (total > 0 ? " (" + FormatUtils.percent((double) node.totalSize() / total) + ")" : "");
    }

    private void applyTheme() {
        Color background = getBackground();
        Color foreground = getForeground();
        Font font = getFont();
        plot.setBackgroundPaint(background);
        plot.setOutlinePaint(background);
        plot.setDefaultSectionOutlinePaint(background);
        plot.setLabelPaint(foreground);
        plot.setLabelLinkPaint(labelLinkColor(foreground, background));
        plot.setLabelLinkStroke(new BasicStroke(1f));
        if (font != null) {
            plot.setLabelFont(font);
        }
        var chart = chartPanel.getChart();
        if (chart != null) {
            chart.setBackgroundPaint(background);
        }
        chartPanel.setBackground(background);
        chartPanel.repaint();
    }

    private static Color labelLinkColor(Color foreground, Color background) {
        float backgroundWeight = 0.45f;
        float foregroundWeight = 1f - backgroundWeight;
        return new Color(
                Math.round(foreground.getRed() * foregroundWeight + background.getRed() * backgroundWeight),
                Math.round(foreground.getGreen() * foregroundWeight + background.getGreen() * backgroundWeight),
                Math.round(foreground.getBlue() * foregroundWeight + background.getBlue() * backgroundWeight));
    }

    /**
     * Slice labels: "name" on the first line, "12.3 GB (45.2%)" on the second.
     * Breaking the line explicitly keeps narrow panels from wrapping awkwardly
     * in the middle of the size ("SteamLibrary — 276.4" / "GB (45.6%)").
     */
    @SuppressWarnings("unchecked")
    private record DiskUsageLabelGenerator() implements PieSectionLabelGenerator {

        @Override
        public String generateSectionLabel(PieDataset dataset, Comparable key) {
            Number value = dataset.getValue(key);
            if (value == null) {
                return String.valueOf(key);
            }
            String size = FormatUtils.bytes(value.longValue());
            return key + "\n" + size + percentOf(dataset, value);
        }

        @Override
        public AttributedString generateAttributedSectionLabel(PieDataset dataset, Comparable key) {
            return new AttributedString(generateSectionLabel(dataset, key));
        }

        private static <K extends Comparable<K>> String percentOf(PieDataset<K> dataset, Number value) {
            double total = 0;
            for (var other : dataset.getKeys()) {
                Number number = dataset.getValue(other);
                if (number != null) {
                    total += number.doubleValue();
                }
            }
            return total > 0 ? " (" + FormatUtils.percent(value.doubleValue() / total) + ")" : "";
        }
    }
}
