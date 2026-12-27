package com.luoboduner.moo.info.ui.form;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.*;
import lombok.Getter;
import oshi.hardware.CentralProcessor;
import oshi.hardware.Sensors;

import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.luoboduner.moo.info.util.CpuMemoryMetrics.UNKNOWN;
import static com.luoboduner.moo.info.util.I18n.text;

/** CPU monitor; native sampling runs exclusively through the shared sampler. */
@Getter
public class CpuForm {
    private JPanel mainPanel;
    private JProgressBar scuProgressBar;
    private JPanel pcuPanel;
    private JPanel scuPanel;
    private JPanel pcuProgressBarPanel;
    private JLabel scuTitleLabel;
    private JLabel pcuTitleLabel;
    private JTextPane cpuInfoTextPane;
    private JPanel panel1;
    private JPanel pcfPanel;
    private JLabel pcfLabel;
    private JLabel usageLabel;
    private JLabel freqLabel;
    private JLabel InterruptsLabel;
    private JLabel contextSwitchesLabel;
    private JScrollPane scrollPaneLeft;
    private JScrollPane scrollPaneRight;
    private JLabel temperatureLabel;
    private JLabel voltageLabel;
    private JLabel fanSpeedsLabel;
    private JSplitPane splitPane;
    private JPanel chartPanel;

    private static CpuForm cpuForm;
    private final CpuMemoryMetrics.CpuBaseline baseline = new CpuMemoryMetrics.CpuBaseline();
    private MetricTrend trend;
    private String cachedInfo;
    private String displayedInfo;
    private List<CpuMemoryMetrics.Core> drawnCores = List.of();
    private final Map<Integer, CoreRow> coreRows = new HashMap<>();
    private boolean initialized;
    private final JLabel sampleLabel = new JLabel();
    private final JLabel topologyLabel = new JLabel();
    private String topologyInfoSignature;
    private long lastGeneration = Long.MIN_VALUE;

    private record CoreRow(JProgressBar load, JLabel frequency) {}
    private record Snapshot(long millis, CpuMemoryMetrics.Load load, List<CpuMemoryMetrics.Core> cores,
                            long[] frequencies, boolean appleSilicon, String hardware,
                            long interrupts, long switches, double temperature, double voltage, int[] fans) {}

    public static synchronized CpuForm getInstance() {
        if (cpuForm == null) cpuForm = new CpuForm();
        return cpuForm;
    }

    public static void init() {
        if (!SwingUtilities.isEventDispatchThread()) {
            EdtUtil.run(CpuForm::init);
            return;
        }
        CpuForm form = getInstance();
        if (form.initialized) return;
        form.initialized = true;
        form.initUi();
        SamplingService.register("cpu", 1000, form::sample);
    }

    private void initUi() {
        mainPanel.removeAll();
        mainPanel.setLayout(new BorderLayout());
        splitPane.setLeftComponent(scrollPaneLeft);
        splitPane.setRightComponent(scrollPaneRight);
        splitPane.setResizeWeight(0.44);
        splitPane.setDividerSize(8);
        splitPane.setContinuousLayout(true);
        splitPane.setBorder(BorderFactory.createEmptyBorder());
        scrollPaneLeft.setMinimumSize(new Dimension(180, 120));
        scrollPaneRight.setMinimumSize(new Dimension(180, 120));
        mainPanel.add(splitPane, BorderLayout.CENTER);
        ScrollUtil.smoothPane(scrollPaneLeft);
        ScrollUtil.smoothPane(scrollPaneRight);
        SwingUtilities.invokeLater(() -> splitPane.setDividerLocation(0.44));

        MetricCards.Column overview = new MetricCards.Column();
        scrollPaneLeft.setViewportView(overview);
        scrollPaneLeft.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scuPanel.removeAll();
        scuPanel.setLayout(new BorderLayout(0, 8));
        MetricCards.card(scuPanel);
        scuTitleLabel.setText(text("System CPU load", "系统 CPU 使用率"));
        MetricCards.title(scuTitleLabel);
        JPanel heading = new JPanel(new BorderLayout(8, 0));
        heading.add(scuTitleLabel, BorderLayout.WEST);
        heading.add(usageLabel, BorderLayout.EAST);
        MetricCards.value(usageLabel);
        MetricCards.text(usageLabel, "N/A");
        scuPanel.add(heading, BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout(0, 6));
        MetricCards.progress(scuProgressBar, UNKNOWN);
        center.add(scuProgressBar, BorderLayout.NORTH);
        chartPanel.removeAll();
        chartPanel.setLayout(new BorderLayout());
        trend = new MetricTrend(text("CPU", "CPU"));
        JLabel trendTitle = new JLabel(text("CPU trend · last 60 seconds", "CPU 趋势 · 最近 60 秒"));
        chartPanel.add(trendTitle, BorderLayout.NORTH);
        chartPanel.add(trend.getPanel(), BorderLayout.CENTER);
        center.add(chartPanel, BorderLayout.CENTER);
        scuPanel.add(center, BorderLayout.CENTER);
        sampleLabel.setText(text("Waiting for a first valid interval…", "等待首个有效采样区间…"));
        scuPanel.add(sampleLabel, BorderLayout.SOUTH);
        overview.addCard(scuPanel);

        JPanel indicators = new JPanel(new BorderLayout(0, 10));
        MetricCards.card(indicators);
        JLabel details = new JLabel(text("CPU counters & sensors", "CPU 计数与传感器"));
        MetricCards.title(details);
        indicators.add(details, BorderLayout.NORTH);
        JPanel tileGrid = new JPanel(new GridLayout(0, 2, 10, 10));
        pcfLabel.setText(text("Reported frequency", "报告频率"));
        pcfPanel.removeAll();
        pcfPanel.setLayout(new BorderLayout(0, 4));
        pcfPanel.add(pcfLabel, BorderLayout.NORTH);
        pcfPanel.add(freqLabel, BorderLayout.CENTER);
        MetricCards.value(freqLabel);
        MetricCards.text(freqLabel, "N/A");
        pcfPanel.setToolTipText(text("OSHI may report nominal rather than live frequency.", "OSHI 可能返回标称频率，而非实时频率。"));
        tileGrid.add(pcfPanel);
        tileGrid.add(MetricCards.metric(text("Temperature", "温度"), temperatureLabel));
        tileGrid.add(MetricCards.metric(text("Voltage", "电压"), voltageLabel));
        tileGrid.add(MetricCards.metric(text("Fan speeds", "风扇转速"), fanSpeedsLabel));
        tileGrid.add(MetricCards.metric(text("Interrupts · total", "中断次数 · 累计"), InterruptsLabel));
        tileGrid.add(MetricCards.metric(text("Context switches · total", "上下文切换 · 累计"), contextSwitchesLabel));
        temperatureLabel.setToolTipText(text("Unavailable when the platform cannot expose CPU temperature.", "平台未提供可用 CPU 温度时显示 N/A。"));
        indicators.add(tileGrid, BorderLayout.CENTER);
        overview.addCard(indicators);
        overview.finish();

        MetricCards.Column detailsColumn = new MetricCards.Column();
        scrollPaneRight.setViewportView(detailsColumn);
        scrollPaneRight.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        pcuPanel.removeAll();
        pcuPanel.setLayout(new BorderLayout(0, 8));
        MetricCards.card(pcuPanel);
        pcuTitleLabel.setText(text("Logical processors", "逻辑处理器"));
        MetricCards.title(pcuTitleLabel);
        JPanel coreHeader = new JPanel(new BorderLayout(0, 4));
        coreHeader.add(pcuTitleLabel, BorderLayout.NORTH);
        topologyLabel.setText(text("Waiting for topology…", "正在读取 CPU 拓扑…"));
        coreHeader.add(topologyLabel, BorderLayout.SOUTH);
        pcuPanel.add(coreHeader, BorderLayout.NORTH);
        pcuProgressBarPanel.removeAll();
        pcuProgressBarPanel.setLayout(new GridBagLayout());
        pcuPanel.add(pcuProgressBarPanel, BorderLayout.CENTER);
        JLabel frequencyNote = new JLabel(text("Frequency is OSHI-reported; may be nominal.", "频率为 OSHI 报告值，可能为标称值。"));
        pcuPanel.add(frequencyNote, BorderLayout.SOUTH);
        detailsColumn.addCard(pcuPanel);

        panel1.removeAll();
        panel1.setLayout(new BorderLayout(0, 6));
        MetricCards.card(panel1);
        JLabel hardware = new JLabel(text("CPU hardware", "CPU 硬件"));
        MetricCards.title(hardware);
        panel1.add(hardware, BorderLayout.NORTH);
        cpuInfoTextPane.setContentType("text/html; charset=utf-8");
        cpuInfoTextPane.setEditable(false);
        cpuInfoTextPane.setText(text("Reading hardware information…", "正在读取硬件信息…"));
        panel1.add(cpuInfoTextPane, BorderLayout.CENTER);
        detailsColumn.addCard(panel1);
        detailsColumn.finish();
        mainPanel.revalidate();
        mainPanel.repaint();
    }

    private void sample() {
        CentralProcessor cpu = App.si.getHardware().getProcessor();
        long[] systemTicks = cpu.getSystemCpuLoadTicks();
        long[][] perTicks = optional(cpu::getProcessorCpuLoadTicks, new long[0][]);
        long millis = System.currentTimeMillis();
        long nanos = System.nanoTime();
        long generation = SamplingService.generation("cpu");
        if (generation != lastGeneration) baseline.reset();
        lastGeneration = generation;
        CpuMemoryMetrics.Load load = baseline.sample(millis, nanos, systemTicks, perTicks);
        int reportedCount = perTicks == null || perTicks.length == 0
                ? Math.max(0, optional(cpu::getLogicalProcessorCount, 0)) : perTicks.length;
        List<CpuMemoryMetrics.Core> cores = CpuMemoryMetrics.cores(reportedCount,
                optional(cpu::getLogicalProcessors, List.of()), optional(cpu::getPhysicalProcessors, List.of()));
        long[] frequency = optional(cpu::getCurrentFreq, new long[0]);
        if (frequency == null) frequency = new long[0];
        String signature = cores.toString();
        if (cachedInfo == null || !Objects.equals(topologyInfoSignature, signature)) {
            cachedInfo = buildCpuInfo(cpu, cores);
            topologyInfoSignature = signature;
        }
        boolean appleSilicon = isAppleSilicon();
        Sensors sensors = optional(() -> App.si.getHardware().getSensors(), null);
        double temperature = sensors == null ? UNKNOWN : optional(sensors::getCpuTemperature, UNKNOWN);
        double voltage = sensors == null ? UNKNOWN : optional(sensors::getCpuVoltage, UNKNOWN);
        int[] fans = sensors == null ? new int[0] : optional(sensors::getFanSpeeds, new int[0]);
        Snapshot snapshot = new Snapshot(millis, load, cores, frequency.clone(), appleSilicon, cachedInfo,
                optional(cpu::getInterrupts, -1L), optional(cpu::getContextSwitches, -1L),
                temperature, voltage, fans == null ? new int[0] : fans.clone());
        SamplingService.publish("cpu", () -> render(snapshot));
    }

    private static boolean isAppleSilicon() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return os.contains("mac") && (arch.equals("aarch64") || arch.equals("arm64"));
    }

    private void render(Snapshot s) {
        double overall = s.load.overall();
        MetricCards.progress(scuProgressBar, overall);
        MetricCards.text(usageLabel, MetricCards.percent(overall));
        sampleLabel.setText(Double.isFinite(overall)
                ? text("Sampled ", "采样于 ") + new java.text.SimpleDateFormat("HH:mm:ss").format(new Date(s.millis))
                : text("Waiting for next valid tick interval…", "等待下一个有效采样区间…"));
        trend.append(s.millis, s.load.discontinuity(), overall);
        if (!drawnCores.equals(s.cores)) rebuildCores(s.cores, s.appleSilicon);
        double[] usage = s.load.perCore();
        for (CpuMemoryMetrics.Core core : s.cores) {
            CoreRow row = coreRows.get(core.index());
            if (row == null) continue;
            double cpuLoad = core.index() < usage.length ? usage[core.index()] : UNKNOWN;
            MetricCards.progress(row.load, cpuLoad);
            // Do not copy a single aggregate OSHI frequency onto every core.
            double hz = s.frequencies.length == s.cores.size()
                    && core.index() < s.frequencies.length ? s.frequencies[core.index()] : UNKNOWN;
            MetricCards.text(row.frequency, MetricCards.frequency(hz));
        }
        double reported = s.frequencies.length == 1 || s.frequencies.length == s.cores.size()
                ? CpuMemoryMetrics.reportedAverageFrequency(s.frequencies) : UNKNOWN;
        MetricCards.text(freqLabel, MetricCards.frequency(reported));
        freqLabel.setToolTipText(text("Reported average, may be nominal; unavailable for partial readings.",
                "报告平均频率，可能为标称值；数据不完整时显示 N/A。"));
        MetricCards.text(InterruptsLabel, count(s.interrupts));
        MetricCards.text(contextSwitchesLabel, count(s.switches));
        MetricCards.text(temperatureLabel, validSensor(s.temperature, 200)
                ? String.format(Locale.getDefault(), "%.1f °C", s.temperature) : "N/A");
        MetricCards.text(voltageLabel, validSensor(s.voltage, 20)
                ? String.format(Locale.getDefault(), "%.2f V", s.voltage) : "N/A");
        String fanText = Arrays.stream(s.fans).filter(rpm -> rpm > 0)
                .mapToObj(rpm -> rpm + " RPM").collect(Collectors.joining(" / "));
        MetricCards.text(fanSpeedsLabel, fanText.isBlank() ? "N/A" : fanText);
        if (!Objects.equals(displayedInfo, s.hardware)) {
            displayedInfo = s.hardware;
            ScrollUtil.setTextAtTop(cpuInfoTextPane, s.hardware);
        }
    }

    private void rebuildCores(List<CpuMemoryMetrics.Core> cores, boolean appleSilicon) {
        drawnCores = cores;
        coreRows.clear();
        pcuProgressBarPanel.removeAll();
        Set<Integer> classes = new HashSet<>();
        for (CpuMemoryMetrics.Core core : cores) if (core.efficiencyClass() >= 0) classes.add(core.efficiencyClass());
        boolean pe = appleSilicon && classes.equals(Set.of(0, 1));
        topologyLabel.setText(cores.size() + " " + text("logical CPUs", "个逻辑 CPU")
                + (classes.size() > 1 ? " · " + text("OSHI core classes", "OSHI 核心分类") : " · " + text("core type not reported", "核心类型未报告")));
        List<CpuMemoryMetrics.Core> sorted = cores.stream()
                .sorted(Comparator.comparingInt(CpuMemoryMetrics.Core::efficiencyClass).reversed()
                        .thenComparingInt(CpuMemoryMetrics.Core::index)).toList();
        int row = 0;
        Integer previousClass = null;
        for (CpuMemoryMetrics.Core core : sorted) {
            int group = core.efficiencyClass();
            if (group >= 0 && !Objects.equals(previousClass, group)) {
                JLabel label = new JLabel(pe
                        ? (group == 1 ? text("P cores · performance", "P 核 · 性能") : text("E cores · efficiency", "E 核 · 能效"))
                        : text("OSHI efficiency class ", "OSHI 核心等级 ") + group);
                label.setFont(label.getFont().deriveFont(Font.BOLD));
                GridBagConstraints c = cell(0, row++, 3, 1, GridBagConstraints.HORIZONTAL);
                c.insets = new Insets(10, 0, 3, 0);
                pcuProgressBarPanel.add(label, c);
                previousClass = group;
            }
            JLabel title = new JLabel("CPU " + core.index());
            JProgressBar bar = new JProgressBar();
            MetricCards.progress(bar, UNKNOWN);
            JLabel frequency = new JLabel("N/A");
            frequency.setHorizontalAlignment(SwingConstants.RIGHT);
            pcuProgressBarPanel.add(title, cell(0, row, 1, 0, GridBagConstraints.NONE));
            pcuProgressBarPanel.add(bar, cell(1, row, 1, 1, GridBagConstraints.HORIZONTAL));
            pcuProgressBarPanel.add(frequency, cell(2, row, 1, 0, GridBagConstraints.HORIZONTAL));
            coreRows.put(core.index(), new CoreRow(bar, frequency));
            row++;
        }
        pcuProgressBarPanel.revalidate();
        pcuProgressBarPanel.repaint();
    }

    private static GridBagConstraints cell(int column, int row, int span, double weight, int fill) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = column; c.gridy = row; c.gridwidth = span;
        c.weightx = weight; c.fill = fill; c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(3, 3, 3, 3);
        return c;
    }

    private static boolean validSensor(double value, double max) {
        return Double.isFinite(value) && value > 0 && value <= max;
    }

    private static String count(long count) {
        return count >= 0 ? java.text.NumberFormat.getIntegerInstance().format(count) : "N/A";
    }

    private static <T> T optional(Supplier<T> supplier, T fallback) {
        try { return supplier.get(); } catch (RuntimeException | LinkageError unavailable) { return fallback; }
    }

    /** Native detail snapshot; callers must invoke on a worker thread. */
    public static String getCpuInfo() {
        CentralProcessor cpu = App.si.getHardware().getProcessor();
        return buildCpuInfo(cpu, CpuMemoryMetrics.cores(Math.max(0,cpu.getLogicalProcessorCount()),
                optional(cpu::getLogicalProcessors, List.of()), optional(cpu::getPhysicalProcessors, List.of())));
    }

    private static String buildCpuInfo(CentralProcessor cpu, List<CpuMemoryMetrics.Core> cores) {
        CentralProcessor.ProcessorIdentifier id = cpu.getProcessorIdentifier();
        StringBuilder builder = new StringBuilder();
        info(builder, text("Name", "名称"), id.getName());
        info(builder, text("Identifier", "标识"), id.getIdentifier());
        info(builder, text("Microarchitecture", "微架构"), id.getMicroarchitecture());
        info(builder, text("Model", "型号"), id.getModel());
        info(builder, text("Family", "家族"), id.getFamily());
        info(builder, text("Processor ID", "处理器 ID"), id.getProcessorID());
        info(builder, text("Vendor", "厂商"), id.getVendor());
        info(builder, text("Vendor frequency", "厂商标称频率"), MetricCards.frequency(id.getVendorFreq()));
        info(builder, text("Stepping", "步进"), id.getStepping());
        info(builder, text("Packages", "物理封装"), positiveCount(cpu.getPhysicalPackageCount()));
        info(builder, text("Physical cores", "物理核心"), positiveCount(cpu.getPhysicalProcessorCount()));
        info(builder, text("Logical processors", "逻辑处理器"), positiveCount(cpu.getLogicalProcessorCount()));
        info(builder, text("Reported maximum frequency", "报告最高频率"), MetricCards.frequency(optional(cpu::getMaxFreq, -1L)));
        Set<Integer> classes = new HashSet<>();
        for (CpuMemoryMetrics.Core core : cores) if (core.efficiencyClass() >= 0) classes.add(core.efficiencyClass());
        if (classes.size() > 1) {
            String summary = classes.stream().sorted(Comparator.reverseOrder()).map(group ->
                    (isAppleSilicon() && classes.equals(Set.of(0, 1)) ? group == 1 ? "P" : "E" : "Class " + group)
                            + ": " + cores.stream().filter(core -> core.efficiencyClass() == group).count())
                    .collect(Collectors.joining(" · "));
            info(builder, text("OSHI logical core groups", "OSHI 逻辑核心分组"), summary);
        }
        return builder.toString();
    }

    private static String positiveCount(int count) { return count > 0 ? String.valueOf(count) : "N/A"; }
    private static void info(StringBuilder b, String name, String value) {
        b.append("<b>").append(MetricCards.html(name)).append(": </b>")
                .append(MetricCards.html(value)).append("<br/>");
    }

    {
// GUI initializer generated by IntelliJ IDEA GUI Designer
// >>> IMPORTANT!! <<<
// DO NOT EDIT OR ADD ANY CODE HERE!
        $$$setupUI$$$();
    }

    /**
     * Method generated by IntelliJ IDEA GUI Designer
     * >>> IMPORTANT!! <<<
     * DO NOT edit this method OR call it in your code!
     *
     * @noinspection ALL
     */
    private void $$$setupUI$$$() {
        mainPanel = new JPanel();
        mainPanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        splitPane = new JSplitPane();
        splitPane.setContinuousLayout(true);
        splitPane.setDividerLocation(300);
        splitPane.setDividerSize(14);
        mainPanel.add(splitPane, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, new Dimension(200, 200), null, 0, false));
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(1, 1, new Insets(10, 10, 10, 0), -1, -1));
        splitPane.setLeftComponent(panel2);
        scrollPaneLeft = new JScrollPane();
        panel2.add(scrollPaneLeft, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new GridLayoutManager(5, 1, new Insets(8, 0, 0, 0), -1, -1));
        scrollPaneLeft.setViewportView(panel3);
        scuPanel = new JPanel();
        scuPanel.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel3.add(scuPanel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        scuTitleLabel = new JLabel();
        scuTitleLabel.setText("System CPU Usage");
        scuPanel.add(scuTitleLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        scuProgressBar = new JProgressBar();
        scuPanel.add(scuProgressBar, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        pcuPanel = new JPanel();
        pcuPanel.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel3.add(pcuPanel, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        pcuTitleLabel = new JLabel();
        pcuTitleLabel.setText("Processor CPU Usage");
        pcuPanel.add(pcuTitleLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        pcuProgressBarPanel = new JPanel();
        pcuProgressBarPanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        pcuPanel.add(pcuProgressBarPanel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        panel1 = new JPanel();
        panel1.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel3.add(panel1, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        pcfLabel = new JLabel();
        pcfLabel.setText("Processor CPU Frequency");
        panel1.add(pcfLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        pcfPanel = new JPanel();
        pcfPanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel1.add(pcfPanel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel3.add(spacer1, new GridConstraints(4, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_VERTICAL, 1, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        chartPanel = new JPanel();
        chartPanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel3.add(chartPanel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel4 = new JPanel();
        panel4.setLayout(new GridLayoutManager(3, 1, new Insets(10, 0, 10, 10), -1, -1));
        splitPane.setRightComponent(panel4);
        scrollPaneRight = new JScrollPane();
        panel4.add(scrollPaneRight, new GridConstraints(0, 0, 3, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel5 = new JPanel();
        panel5.setLayout(new GridLayoutManager(2, 1, new Insets(0, 0, 0, 0), -1, -1));
        scrollPaneRight.setViewportView(panel5);
        final JPanel panel6 = new JPanel();
        panel6.setLayout(new GridLayoutManager(1, 1, new Insets(0, 10, 10, 10), -1, -1));
        panel5.add(panel6, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        cpuInfoTextPane = new JTextPane();
        cpuInfoTextPane.setEditable(true);
        panel6.add(cpuInfoTextPane, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel7 = new JPanel();
        panel7.setLayout(new GridLayoutManager(6, 3, new Insets(10, 10, 10, 10), -1, -1));
        panel5.add(panel7, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel8 = new JPanel();
        panel8.setLayout(new GridLayoutManager(2, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel7.add(panel8, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label1 = new JLabel();
        label1.setText("Usage");
        panel8.add(label1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        usageLabel = new JLabel();
        usageLabel.setText("Label");
        panel8.add(usageLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel9 = new JPanel();
        panel9.setLayout(new GridLayoutManager(2, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel7.add(panel9, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label2 = new JLabel();
        label2.setText("Freq");
        panel9.add(label2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        freqLabel = new JLabel();
        freqLabel.setText("Label");
        panel9.add(freqLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel10 = new JPanel();
        panel10.setLayout(new GridLayoutManager(2, 1, new Insets(10, 0, 0, 0), -1, -1));
        panel7.add(panel10, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label3 = new JLabel();
        label3.setText("Interrupts");
        panel10.add(label3, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        InterruptsLabel = new JLabel();
        InterruptsLabel.setText("Label");
        panel10.add(InterruptsLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel11 = new JPanel();
        panel11.setLayout(new GridLayoutManager(2, 1, new Insets(10, 0, 0, 0), -1, -1));
        panel7.add(panel11, new GridConstraints(4, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label4 = new JLabel();
        label4.setText("Temperature");
        panel11.add(label4, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        temperatureLabel = new JLabel();
        temperatureLabel.setText("Label");
        panel11.add(temperatureLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel12 = new JPanel();
        panel12.setLayout(new GridLayoutManager(2, 1, new Insets(10, 0, 0, 0), -1, -1));
        panel7.add(panel12, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label5 = new JLabel();
        label5.setText("Context Switches");
        panel12.add(label5, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        contextSwitchesLabel = new JLabel();
        contextSwitchesLabel.setText("Label");
        panel12.add(contextSwitchesLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel13 = new JPanel();
        panel13.setLayout(new GridLayoutManager(2, 1, new Insets(10, 0, 0, 0), -1, -1));
        panel7.add(panel13, new GridConstraints(4, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label6 = new JLabel();
        label6.setText("Voltage");
        panel13.add(label6, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        voltageLabel = new JLabel();
        voltageLabel.setText("Label");
        panel13.add(voltageLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel14 = new JPanel();
        panel14.setLayout(new GridLayoutManager(2, 1, new Insets(10, 0, 0, 0), -1, -1));
        panel7.add(panel14, new GridConstraints(4, 2, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label7 = new JLabel();
        label7.setText("Fan Speeds");
        panel14.add(label7, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        fanSpeedsLabel = new JLabel();
        fanSpeedsLabel.setText("Label");
        panel14.add(fanSpeedsLabel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JSeparator separator1 = new JSeparator();
        panel7.add(separator1, new GridConstraints(1, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JSeparator separator2 = new JSeparator();
        panel7.add(separator2, new GridConstraints(3, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JSeparator separator3 = new JSeparator();
        panel7.add(separator3, new GridConstraints(5, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
