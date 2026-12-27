package com.luoboduner.moo.info.util;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;

/** Small theme-friendly building blocks for monitor pages, without a prescribed fixed width. */
public final class MetricCards {
    private MetricCards() {}

    public static String percent(double value) {
        return Double.isFinite(value) && value >= 0 && value <= 100
                ? String.format(Locale.getDefault(), "%.1f%%", value) : "N/A";
    }

    public static void progress(JProgressBar bar, double value) {
        boolean known = Double.isFinite(value) && value >= 0 && value <= 100;
        bar.setMinimum(0);
        bar.setMaximum(100);
        bar.setValue(known ? (int) Math.round(value) : 0);
        bar.setStringPainted(true);
        bar.setString(percent(value));
        bar.setToolTipText(percent(value));
        bar.setEnabled(known);
    }

    public static String frequency(double hertz) {
        return Double.isFinite(hertz) && hertz > 0
                ? String.format(Locale.getDefault(), "%.2f GHz", hertz / 1_000_000_000.0) : "N/A";
    }

    public static String html(String text) {
        return text == null || text.isBlank() || "unknown".equalsIgnoreCase(text.trim()) ? "N/A"
                : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    public static class Column extends JPanel implements Scrollable {
        private int row;
        public Column() {
            super(new GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        }
        public void addCard(Component component) {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = row++;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.anchor = GridBagConstraints.NORTHWEST;
            c.insets = new Insets(0, 0, 10, 0);
            add(component, c);
        }
        public void finish() {
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = row;
            c.weightx = 1;
            c.weighty = 1;
            c.fill = GridBagConstraints.BOTH;
            add(Box.createGlue(), c);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) { return 18; }
        @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(18, (orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width) - 18);
        }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    public static void card(JPanel panel) {
        // UI defaults supply a border that is readable under both FlatLaf themes.
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UIManager.getColor("Component.borderColor") != null
                        ? UIManager.getColor("Component.borderColor") : new Color(0x808080)),
                BorderFactory.createEmptyBorder(12, 12, 12, 12)));
    }

    public static void title(JLabel label) {
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 2f));
    }

    public static void value(JLabel label) {
        label.setFont(label.getFont().deriveFont(Font.BOLD, label.getFont().getSize2D() + 4f));
    }

    public static JPanel metric(String title, JLabel label) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        JLabel key = new JLabel(title);
        key.setLabelFor(label);
        panel.add(key, BorderLayout.NORTH);
        panel.add(label, BorderLayout.CENTER);
        value(label);
        label.setText("N/A");
        return panel;
    }

    public static void text(JLabel label, String text) {
        label.setText(text);
        label.setToolTipText(text);
    }
}
