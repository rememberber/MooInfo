package com.luoboduner.moo.info.ui.form;

import cn.hutool.core.io.unit.DataSizeUtil;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.*;
import lombok.Getter;
import oshi.hardware.GlobalMemory;
import oshi.hardware.PhysicalMemory;
import oshi.hardware.VirtualMemory;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

import static com.luoboduner.moo.info.util.CpuMemoryMetrics.UNKNOWN;
import static com.luoboduner.moo.info.util.I18n.text;

/** Memory monitor separates system RAM, virtual memory, swap, and MooInfo's JVM heap. */
@Getter
public class MemoryForm {
    private static MemoryForm memoryForm;
    private JPanel mainPanel;
    private JProgressBar physicalMemoryProgressBar;
    private JProgressBar virtualMemoryProgressBar;
    private JLabel physicalMemoryTitle;
    private JLabel physicalMemoryUsed;
    private JLabel physicalMemoryAvailable;
    private JLabel virtualMemoryTitle;
    private JLabel virtualMemoryUsed;
    private JLabel virtualMemoryAvailable;
    private JLabel swapUsedLabel;
    private JProgressBar swapProgressBar;
    private JLabel swapAvailableLabel;
    private JLabel swapTitle;
    private JLabel jvmMemoryTitle;
    private JProgressBar jvmProgressBar;
    private JLabel jvmUsedLabel;
    private JLabel jvmAvailableLabel;
    private JLabel physicalMemoryInfoLabel;
    private JScrollPane scrollPane;
    private JTextPane physicalMemoryInfoTextPane;

    private boolean initialized;
    private MetricTrend trend;
    private String cachedHardware;
    private String displayedHardware;
    private long lastMillis = Long.MIN_VALUE;
    private long lastNanos = Long.MIN_VALUE;
    private long lastPageIn = -1;
    private long lastPageOut = -1;
    private long lastGeneration = Long.MIN_VALUE;
    private final JLabel pressureLabel = new JLabel();
    private final JLabel pageInLabel = new JLabel();
    private final JLabel pageOutLabel = new JLabel();
    private final JLabel sampleLabel = new JLabel();

    private record Snapshot(long millis, boolean gap,
                            CpuMemoryMetrics.Usage physical, CpuMemoryMetrics.Usage virtual,
                            CpuMemoryMetrics.Usage swap, CpuMemoryMetrics.Usage heap, long heapMax,
                            long pageIn, long pageOut, double pageInRate, double pageOutRate,
                            String hardware) {}

    public static synchronized MemoryForm getInstance() {
        if (memoryForm == null) memoryForm = new MemoryForm();
        return memoryForm;
    }

    public static void init() {
        if (!SwingUtilities.isEventDispatchThread()) {
            EdtUtil.run(MemoryForm::init);
            return;
        }
        MemoryForm form = getInstance();
        if (form.initialized) return;
        form.initialized = true;
        form.initUi();
        SamplingService.register("memory", 1000, form::sample);
    }

    private void initUi() {
        mainPanel.removeAll();
        mainPanel.setLayout(new BorderLayout());
        mainPanel.add(scrollPane, BorderLayout.CENTER);
        MetricCards.Column column = new MetricCards.Column();
        scrollPane.setViewportView(column);
        scrollPane.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        ScrollUtil.smoothPane(scrollPane);

        JPanel physical = usageCard(physicalMemoryTitle, text("Physical memory · system RAM", "物理内存 · 系统 RAM"),
                physicalMemoryProgressBar, physicalMemoryUsed, physicalMemoryAvailable);
        JPanel trendPanel = new JPanel(new BorderLayout(0, 6));
        JLabel title = new JLabel(text("Memory trend · last 60 seconds", "内存趋势 · 最近 60 秒"));
        MetricCards.title(title);
        trend = new MetricTrend(text("Physical RAM", "物理内存"), text("Swap", "交换空间"),
                text("MooInfo JVM heap", "MooInfo JVM 堆"));
        trendPanel.add(title, BorderLayout.NORTH);
        trendPanel.add(trend.getPanel(), BorderLayout.CENTER);
        JPanel pressure = new JPanel(new BorderLayout(0, 4));
        pressureLabel.setText(text("Memory pressure: N/A (not exposed by OSHI)", "内存压力：N/A（OSHI 未提供该指标）"));
        pressureLabel.setToolTipText(text("RAM usage is not a reliable substitute for operating-system memory pressure.",
                "RAM 使用率不能代表操作系统内存压力。"));
        pressure.add(pressureLabel, BorderLayout.NORTH);
        sampleLabel.setText(text("Waiting for sample…", "等待采样…"));
        pressure.add(sampleLabel, BorderLayout.SOUTH);
        trendPanel.add(pressure, BorderLayout.SOUTH);
        physical.add(trendPanel, BorderLayout.SOUTH);
        column.addCard(physical);

        JPanel virtualMemory = usageCard(virtualMemoryTitle, text("Virtual memory · OSHI estimate", "虚拟内存 · OSHI 估计"),
                virtualMemoryProgressBar, virtualMemoryUsed, virtualMemoryAvailable);
        virtualMemory.setToolTipText(text("Platform-reported virtual memory capacity, not process heap or physical RAM.",
                "系统平台报告的虚拟内存容量，并非进程堆或物理 RAM。"));
        column.addCard(virtualMemory);

        JPanel swap = usageCard(swapTitle, text("Swap space", "交换空间"), swapProgressBar, swapUsedLabel, swapAvailableLabel);
        JPanel swapCounters = new JPanel(new GridLayout(0, 1, 0, 4));
        pageInLabel.setText(text("Page in: N/A", "换入页数：N/A"));
        pageOutLabel.setText(text("Page out: N/A", "换出页数：N/A"));
        swapCounters.add(pageInLabel);
        swapCounters.add(pageOutLabel);
        swapCounters.setToolTipText(text("OSHI-reported cumulative page counters and interval rates. Availability varies by OS.",
                "OSHI 报告的累计换页次数和区间速率，不同系统支持情况不同。"));
        swap.add(swapCounters, BorderLayout.SOUTH);
        column.addCard(swap);

        JPanel heap = usageCard(jvmMemoryTitle, text("MooInfo JVM heap · not system RAM", "MooInfo JVM 堆 · 非系统 RAM"),
                jvmProgressBar, jvmUsedLabel, jvmAvailableLabel);
        heap.setToolTipText(text("Heap usage compared with bytes committed by the JVM. Heap max is a separate limit.",
                "堆使用率以 JVM 已提交容量为分母；最大堆容量是独立的限制。"));
        column.addCard(heap);

        JPanel hardware = new JPanel(new BorderLayout(0, 8));
        MetricCards.card(hardware);
        physicalMemoryInfoLabel.setText(text("Physical memory hardware", "物理内存硬件"));
        MetricCards.title(physicalMemoryInfoLabel);
        hardware.add(physicalMemoryInfoLabel, BorderLayout.NORTH);
        physicalMemoryInfoTextPane.setContentType("text/html; charset=utf-8");
        physicalMemoryInfoTextPane.setEditable(false);
        physicalMemoryInfoTextPane.setText(text("Reading memory hardware…", "正在读取内存硬件…"));
        hardware.add(physicalMemoryInfoTextPane, BorderLayout.CENTER);
        column.addCard(hardware);
        column.finish();
        mainPanel.revalidate();
        mainPanel.repaint();
    }

    private static JPanel usageCard(JLabel title, String label, JProgressBar bar, JLabel used, JLabel available) {
        JPanel card = new JPanel(new BorderLayout(0, 10));
        MetricCards.card(card);
        title.setText(label);
        MetricCards.title(title);
        card.add(title, BorderLayout.NORTH);
        JPanel center = new JPanel(new BorderLayout(0, 6));
        MetricCards.progress(bar, UNKNOWN);
        center.add(bar, BorderLayout.NORTH);
        JPanel labels = new JPanel(new GridLayout(0, 1, 0, 3));
        MetricCards.text(used, "N/A");
        MetricCards.text(available, "N/A");
        labels.add(used);
        labels.add(available);
        center.add(labels, BorderLayout.CENTER);
        card.add(center, BorderLayout.CENTER);
        return card;
    }

    private void sample() {
        GlobalMemory memory = App.si.getHardware().getMemory();
        long total = memory.getTotal();
        CpuMemoryMetrics.Usage physical = CpuMemoryMetrics.Usage.ofAvailable(memory.getAvailable(), total);
        VirtualMemory vm = optional(memory::getVirtualMemory, null);
        CpuMemoryMetrics.Usage virtual = vm == null ? CpuMemoryMetrics.Usage.ofUsed(-1,-1)
                : CpuMemoryMetrics.Usage.ofUsed(optional(vm::getVirtualInUse,-1L), optional(vm::getVirtualMax,-1L));
        CpuMemoryMetrics.Usage swap = vm == null ? CpuMemoryMetrics.Usage.ofUsed(-1,-1)
                : CpuMemoryMetrics.Usage.ofUsed(optional(vm::getSwapUsed,-1L), optional(vm::getSwapTotal,-1L));
        long pageIn = vm == null ? -1 : optional(vm::getSwapPagesIn,-1L);
        long pageOut = vm == null ? -1 : optional(vm::getSwapPagesOut,-1L);
        MemoryUsage jvm = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        CpuMemoryMetrics.Usage heap = CpuMemoryMetrics.Usage.ofUsed(jvm.getUsed(), jvm.getCommitted());
        long millis = System.currentTimeMillis();
        long nanos = System.nanoTime();
        long generation = SamplingService.generation("memory");
        boolean continuous = generation == lastGeneration
                && CpuMemoryMetrics.continuous(lastMillis, lastNanos, millis, nanos);
        lastGeneration = generation;
        double inRate = CpuMemoryMetrics.rate(lastPageIn, pageIn, nanos-lastNanos, continuous);
        double outRate = CpuMemoryMetrics.rate(lastPageOut, pageOut, nanos-lastNanos, continuous);
        lastMillis=millis; lastNanos=nanos; lastPageIn=pageIn; lastPageOut=pageOut;

        Snapshot snapshot = new Snapshot(millis, !continuous, physical, virtual, swap, heap, jvm.getMax(),
                pageIn, pageOut, inRate, outRate, cachedHardware);
        SamplingService.publish("memory", () -> render(snapshot));

        // DIMM inventory can use system_profiler on macOS. Show live numbers
        // first, then fetch static details once on this same background worker.
        if (cachedHardware == null) {
            cachedHardware = buildMemoryInfo(memory);
            String hardware = cachedHardware;
            SamplingService.publish("memory", () -> renderHardware(hardware));
        }
    }

    private void render(Snapshot s) {
        renderUsage(s.physical, physicalMemoryProgressBar, physicalMemoryUsed, physicalMemoryAvailable, false);
        renderUsage(s.virtual, virtualMemoryProgressBar, virtualMemoryUsed, virtualMemoryAvailable, false);
        renderUsage(s.swap, swapProgressBar, swapUsedLabel, swapAvailableLabel, true);
        MetricCards.progress(jvmProgressBar, s.heap.percent());
        if (s.heap.known() && s.heap.total() > 0) {
            MetricCards.text(jvmUsedLabel, text("Used ", "已使用 ") + bytes(s.heap.used())
                    + " / " + text("Committed ", "已提交 ") + bytes(s.heap.total()));
            MetricCards.text(jvmAvailableLabel, text("Max heap: ", "最大堆：") + bytes(s.heapMax));
        } else {
            MetricCards.text(jvmUsedLabel, "N/A");
            MetricCards.text(jvmAvailableLabel, text("Max heap: ", "最大堆：") + bytes(s.heapMax));
        }
        MetricCards.text(pageInLabel, pageText(text("Page in", "换入页数"), s.pageIn, s.pageInRate));
        MetricCards.text(pageOutLabel, pageText(text("Page out", "换出页数"), s.pageOut, s.pageOutRate));
        trend.append(s.millis, s.gap, s.physical.percent(), s.swap.percent(), s.heap.percent());
        sampleLabel.setText(text("Sampled ", "采样于 ") + new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date(s.millis)));
        if (s.hardware != null) renderHardware(s.hardware);
    }

    private void renderHardware(String info) {
        if (!Objects.equals(displayedHardware, info)) {
            displayedHardware = info;
            ScrollUtil.setTextAtTop(physicalMemoryInfoTextPane, info);
        }
    }

    private static void renderUsage(CpuMemoryMetrics.Usage usage, JProgressBar bar, JLabel used, JLabel free, boolean swap) {
        MetricCards.progress(bar, usage.percent());
        if (usage.known() && usage.total() > 0) {
            MetricCards.text(used, text("Used ", "已使用 ") + bytes(usage.used())
                    + " / " + text("Total ", "总计 ") + bytes(usage.total()));
            MetricCards.text(free, text("Available ", "可用 ") + bytes(usage.available()));
        } else if (swap && usage.known()) {
            MetricCards.text(used, text("No swap currently allocated", "当前没有分配交换空间"));
            MetricCards.text(free, text("Swap capacity: 0 B", "交换空间容量：0 B"));
        } else {
            MetricCards.text(used, text("Usage: N/A", "使用量：N/A"));
            MetricCards.text(free, text("Available: N/A", "可用量：N/A"));
        }
    }

    private static String pageText(String label, long counter, double rate) {
        return label + ": " + (counter >= 0 ? NumberFormat.getIntegerInstance().format(counter) : "N/A")
                + " · " + (Double.isFinite(rate) && rate >= 0
                        ? String.format(Locale.getDefault(), "%.1f", rate) + text(" pages/s", " 页/秒")
                        : text("rate N/A", "速率 N/A"));
    }

    private static String bytes(long value) {
        return value >= 0 ? DataSizeUtil.format(value) : "N/A";
    }

    private static <T> T optional(Supplier<T> supplier, T fallback) {
        try { return supplier.get(); } catch (RuntimeException | LinkageError unavailable) { return fallback; }
    }

    /** Native detail snapshot; callers must invoke on a worker thread. */
    public static String getMemoryInfo() {
        return buildMemoryInfo(App.si.getHardware().getMemory());
    }

    private static String buildMemoryInfo(GlobalMemory memory) {
        StringBuilder builder = new StringBuilder();
        long total = optional(memory::getTotal, -1L), pageSize = optional(memory::getPageSize, -1L);
        info(builder, text("Physical total", "物理内存总量"), total > 0 ? bytes(total) : "N/A");
        info(builder, text("Page size", "页大小"), pageSize > 0 ? bytes(pageSize) : "N/A");
        List<PhysicalMemory> modules = optional(memory::getPhysicalMemory, List.of());
        if (modules == null || modules.isEmpty()) {
            builder.append("<br/>").append(MetricCards.html(text("Physical module details are not exposed by this platform.",
                    "当前平台未提供可读取的物理内存模块详情。"))).append("<br/>");
            return builder.toString();
        }
        for (int i=0; i<modules.size(); i++) {
            PhysicalMemory module = modules.get(i);
            if (module == null) continue;
            builder.append("<br/>");
            info(builder, text("Physical module", "物理内存模块"), "#" + i);
            info(builder, text("Bank label", "插槽标签"), module.getBankLabel());
            info(builder, text("Manufacturer", "制造商"), module.getManufacturer());
            info(builder, text("Capacity", "容量"), module.getCapacity() > 0 ? bytes(module.getCapacity()) : "N/A");
            info(builder, text("Memory type", "内存类型"), module.getMemoryType());
            long speed = module.getClockSpeed();
            info(builder, text("Reported clock", "报告时钟"), speed > 0
                    ? String.format(Locale.getDefault(), "%.0f MHz", speed / 1_000_000.0) : "N/A");
        }
        return builder.toString();
    }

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
        mainPanel.setLayout(new GridLayoutManager(1, 1, new Insets(10, 10, 10, 10), -1, -1));
        scrollPane = new JScrollPane();
        mainPanel.add(scrollPane, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        scrollPane.setBorder(BorderFactory.createTitledBorder(BorderFactory.createEmptyBorder(), null, TitledBorder.DEFAULT_JUSTIFICATION, TitledBorder.DEFAULT_POSITION, null, null));
        final JPanel panel1 = new JPanel();
        panel1.setLayout(new GridLayoutManager(7, 1, new Insets(0, 0, 0, 0), -1, -1));
        scrollPane.setViewportView(panel1);
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(3, 3, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        physicalMemoryTitle = new JLabel();
        physicalMemoryTitle.setText("Physical Memory");
        panel2.add(physicalMemoryTitle, new GridConstraints(0, 0, 1, 3, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        physicalMemoryProgressBar = new JProgressBar();
        panel2.add(physicalMemoryProgressBar, new GridConstraints(1, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        physicalMemoryUsed = new JLabel();
        physicalMemoryUsed.setText("Used -");
        panel2.add(physicalMemoryUsed, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        physicalMemoryAvailable = new JLabel();
        physicalMemoryAvailable.setText("- Available");
        panel2.add(physicalMemoryAvailable, new GridConstraints(2, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel2.add(spacer1, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new GridLayoutManager(3, 3, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel3, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        virtualMemoryTitle = new JLabel();
        virtualMemoryTitle.setText("Virtual Memory");
        panel3.add(virtualMemoryTitle, new GridConstraints(0, 0, 1, 3, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        virtualMemoryProgressBar = new JProgressBar();
        panel3.add(virtualMemoryProgressBar, new GridConstraints(1, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        virtualMemoryUsed = new JLabel();
        virtualMemoryUsed.setText("Used -");
        panel3.add(virtualMemoryUsed, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        virtualMemoryAvailable = new JLabel();
        virtualMemoryAvailable.setText("- Available");
        panel3.add(virtualMemoryAvailable, new GridConstraints(2, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer2 = new Spacer();
        panel3.add(spacer2, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JPanel panel4 = new JPanel();
        panel4.setLayout(new GridLayoutManager(3, 3, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel4, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        swapTitle = new JLabel();
        swapTitle.setText("Swap");
        panel4.add(swapTitle, new GridConstraints(0, 0, 1, 3, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        swapProgressBar = new JProgressBar();
        panel4.add(swapProgressBar, new GridConstraints(1, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        swapUsedLabel = new JLabel();
        swapUsedLabel.setText("Used -");
        panel4.add(swapUsedLabel, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        swapAvailableLabel = new JLabel();
        swapAvailableLabel.setText("- Available");
        panel4.add(swapAvailableLabel, new GridConstraints(2, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer3 = new Spacer();
        panel4.add(spacer3, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JPanel panel5 = new JPanel();
        panel5.setLayout(new GridLayoutManager(3, 3, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel5, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        jvmMemoryTitle = new JLabel();
        jvmMemoryTitle.setText("Java Runtime Memory of MooInfo");
        panel5.add(jvmMemoryTitle, new GridConstraints(0, 0, 1, 3, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        jvmProgressBar = new JProgressBar();
        panel5.add(jvmProgressBar, new GridConstraints(1, 0, 1, 3, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        jvmUsedLabel = new JLabel();
        jvmUsedLabel.setText("Used -");
        panel5.add(jvmUsedLabel, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        jvmAvailableLabel = new JLabel();
        jvmAvailableLabel.setText("- Available");
        panel5.add(jvmAvailableLabel, new GridConstraints(2, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer4 = new Spacer();
        panel5.add(spacer4, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final Spacer spacer5 = new Spacer();
        panel1.add(spacer5, new GridConstraints(6, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_VERTICAL, 1, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel6 = new JPanel();
        panel6.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel6, new GridConstraints(5, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        physicalMemoryInfoLabel = new JLabel();
        physicalMemoryInfoLabel.setText("Physical Memory Info");
        panel6.add(physicalMemoryInfoLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        physicalMemoryInfoTextPane = new JTextPane();
        panel6.add(physicalMemoryInfoTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JSeparator separator1 = new JSeparator();
        panel1.add(separator1, new GridConstraints(4, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
