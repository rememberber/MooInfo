package com.luoboduner.moo.info.util;

import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.DateAxis;
import org.jfree.chart.axis.DateTickUnit;
import org.jfree.chart.axis.DateTickUnitType;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.axis.NumberTickUnit;
import org.jfree.data.time.Millisecond;
import org.jfree.data.time.TimeSeries;
import org.jfree.data.time.TimeSeriesCollection;

import javax.swing.*;
import java.awt.*;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Objects;

/** Timestamped trend, real 60-second domain, fixed percentage range, no zero backfill. EDT-only. */
public final class MetricTrend {
    private static final long WINDOW = 60_000L;
    private static final Color[] ACCENTS = {new Color(0x4F8EDB), new Color(0xD28C38),
            new Color(0x359D85), new Color(0xA875C3)};
    private final TimeSeries[] series;
    private final JFreeChart chart;
    private final ChartPanel panel;
    private long lastMillis = Long.MIN_VALUE;
    private Color lastBackground;
    private Color lastForeground;

    public MetricTrend(String... labels) {
        series = new TimeSeries[labels.length];
        TimeSeriesCollection collection = new TimeSeriesCollection();
        for (int i = 0; i < labels.length; i++) {
            series[i] = new TimeSeries(labels[i]);
            series[i].setMaximumItemAge(WINDOW);
            series[i].setMaximumItemCount(240);
            collection.addSeries(series[i]);
        }
        chart = ChartFactory.createTimeSeriesChart(null, null, null, collection,
                labels.length > 1, true, false);
        chart.setAntiAlias(true);
        DateAxis domain = (DateAxis) chart.getXYPlot().getDomainAxis();
        domain.setDateFormatOverride(new SimpleDateFormat("HH:mm:ss"));
        domain.setTickUnit(new DateTickUnit(DateTickUnitType.SECOND, 15));
        long now = System.currentTimeMillis();
        domain.setRange(new Date(now - WINDOW), new Date(now));
        NumberAxis range = (NumberAxis) chart.getXYPlot().getRangeAxis();
        range.setAutoRange(false);
        range.setRange(0, 100);
        range.setTickUnit(new NumberTickUnit(25));
        range.setNumberFormatOverride(new DecimalFormat("0'%'"));
        chart.getXYPlot().setDomainGridlinesVisible(false);
        for (int i = 0; i < labels.length; i++) {
            chart.getXYPlot().getRenderer().setSeriesPaint(i, ACCENTS[i % ACCENTS.length]);
            chart.getXYPlot().getRenderer().setSeriesStroke(i, new BasicStroke(2f));
        }
        panel = new ChartPanel(chart, false);
        panel.setPreferredSize(new Dimension(320, labels.length > 1 ? 190 : 160));
        panel.setMinimumSize(new Dimension(140, 120));
        panel.setMouseWheelEnabled(false);
        panel.setMouseZoomable(false);
        panel.setPopupMenu(null);
        applyTheme();
    }

    public ChartPanel getPanel() { return panel; }

    public void append(long millis, boolean gap, double... values) {
        if (values.length != series.length) throw new IllegalArgumentException("series count");
        if (lastMillis != Long.MIN_VALUE && millis <= lastMillis) {
            // A wall-clock correction must not create a fake backwards trend.
            for (TimeSeries data : series) data.clear();
            lastMillis = Long.MIN_VALUE;
        }
        if (gap && lastMillis != Long.MIN_VALUE && millis - lastMillis > 1) {
            long midpoint = lastMillis + (millis - lastMillis) / 2;
            for (TimeSeries data : series) data.addOrUpdate(new Millisecond(new Date(midpoint)), (Number) null);
        }
        Millisecond time = new Millisecond(new Date(millis));
        for (int i = 0; i < series.length; i++) {
            double value = values[i];
            Number sample = Double.isFinite(value) && value >= 0 && value <= 100 ? value : null;
            series[i].addOrUpdate(time, sample);
        }
        lastMillis = millis;
        chart.getXYPlot().getDomainAxis().setRange(millis - WINDOW, millis);
        applyTheme();
    }

    private void applyTheme() {
        Color bg = UIManager.getColor("Panel.background");
        Color fg = UIManager.getColor("Label.foreground");
        if (bg == null) bg = Color.WHITE;
        if (fg == null) fg = Color.DARK_GRAY;
        if (Objects.equals(lastBackground, bg) && Objects.equals(lastForeground, fg)) return;
        lastBackground = bg;
        lastForeground = fg;
        chart.setBackgroundPaint(bg);
        chart.getXYPlot().setBackgroundPaint(bg);
        chart.getXYPlot().setOutlinePaint(bg);
        chart.getXYPlot().setRangeGridlinePaint(new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 35));
        chart.getXYPlot().getDomainAxis().setTickLabelPaint(fg);
        chart.getXYPlot().getDomainAxis().setAxisLinePaint(fg);
        chart.getXYPlot().getRangeAxis().setTickLabelPaint(fg);
        chart.getXYPlot().getRangeAxis().setAxisLinePaint(fg);
        if (chart.getLegend() != null) {
            chart.getLegend().setBackgroundPaint(bg);
            chart.getLegend().setItemPaint(fg);
        }
        panel.setBackground(bg);
    }
}
