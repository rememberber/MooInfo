package com.luoboduner.moo.info.ui.form;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import lombok.Getter;
import oshi.software.os.OSProcess;
import oshi.util.FormatUtil;
import oshi.util.PlatformEnum;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileSystemView;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.*;

/** Read-only process inspection. Native snapshots and icon lookup use the shared sampler. */
@Getter
public class ProcessesForm {
    private static final String PAGE_ID = "processes";
    private static final int MAX_ICON_CACHE = 128;
    private static final int MAX_ICON_LOOKUPS = 12;
    private static final int MAX_VISIBLE_ROWS = 48;
    private static final long MAX_SAMPLE_GAP_NS = 30_000_000_000L;
    private static ProcessesForm processesForm;

    private JPanel mainPanel;
    private JTable processTable;
    private JRadioButton cpuButton;
    private JRadioButton cumulativeCpuButton;
    private JRadioButton memButton;
    private JRadioButton perProc;
    private JRadioButton perSystem;
    private JTextField search;
    private JComboBox<String> filter;
    private JLabel sampleLabel;
    private JLabel countLabel;
    private JTextArea details;
    private JScrollPane tableScroll;
    private ProcessTableModel model;
    private TableRowSorter<ProcessTableModel> sorter;
    private boolean initialized;
    private boolean applying;
    private long lastSampleAt;

    // Only the background sampler accesses these mutable maps.
    private Map<ProcessIdentity, Counters> prior = Map.of();
    private long priorAt;
    private long priorGeneration = -1;
    private final LinkedHashMap<String, Optional<Icon>> iconCache = new LinkedHashMap<>(16, .75f, true);
    // EDT publishes identities of visible rows; no file lookup is performed by renderers or scrolling.
    private volatile Set<ProcessIdentity> visibleIdentities = Set.of();

    public static synchronized ProcessesForm getInstance() {
        if (processesForm == null) processesForm = new ProcessesForm();
        return processesForm;
    }

    public static void init() {
        EdtUtil.run(() -> {
            ProcessesForm form = getInstance();
            if (form.initialized) return;
            form.initialized = true;
            form.initUi();
            SamplingService.register(PAGE_ID, 5000, form::sample);
        });
    }

    private static String text(String en, String zh) { return I18n.text(en, zh); }

    private void initUi() {
        mainPanel.removeAll();
        mainPanel.setLayout(new BorderLayout(0, 9));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        search = new JTextField(16);
        search.setToolTipText(text("Search process name or PID", "搜索进程名称或 PID"));
        search.getAccessibleContext().setAccessibleName(search.getToolTipText());
        search.putClientProperty("JTextField.placeholderText", text("Search name or PID", "搜索名称或 PID"));
        filter = new JComboBox<>(new String[] {
                text("All processes", "全部进程"), text("CPU active", "CPU 活跃"),
                text("Memory ≥ 100 MB", "内存 ≥ 100 MB"), text("Awaiting CPU sample", "等待 CPU 采样")
        });
        filter.getAccessibleContext().setAccessibleName(text("Filter processes", "筛选进程"));
        JButton refresh = new JButton(text("Refresh", "刷新"));
        refresh.addActionListener(e -> {
            sampleLabel.setText(text("Refreshing…", "正在刷新…"));
            SamplingService.refresh(PAGE_ID);
        });
        countLabel = new JLabel(" ");
        JPanel searchRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 7, 2));
        searchRow.add(search);
        searchRow.add(filter);
        searchRow.add(refresh);
        searchRow.add(countLabel);

        JPanel settings = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 2));
        settings.add(new JLabel(text("Sort:", "排序：")));
        cpuButton.setText(text("CPU", "CPU"));
        cumulativeCpuButton.setText(text("Lifetime CPU", "累计 CPU"));
        memButton.setText(text("Memory", "内存"));
        ButtonGroup sortBy = new ButtonGroup();
        for (JRadioButton b : List.of(cpuButton, cumulativeCpuButton, memButton)) { sortBy.add(b); settings.add(b); }
        cpuButton.setSelected(true);
        settings.add(new JLabel(text("CPU %:", "CPU 百分比：")));
        perProc.setText(text("One core", "单核"));
        perSystem.setText(text("All cores", "全系统"));
        ButtonGroup units = new ButtonGroup();
        units.add(perProc); units.add(perSystem);
        settings.add(perProc); settings.add(perSystem);
        // Keep previous platform defaults, but store raw ratios so toggles do not resample.
        boolean systemScale = PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS;
        perSystem.setSelected(systemScale); perProc.setSelected(!systemScale);
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(searchRow);
        top.add(settings);
        mainPanel.add(top, BorderLayout.NORTH);

        model = new ProcessTableModel(columnNames(), !systemScale);
        processTable.setModel(model);
        sorter = new TableRowSorter<>(model);
        sorter.setSortable(0, false);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(4, SortOrder.DESCENDING)));
        processTable.setRowSorter(sorter);
        processTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        processTable.setRowHeight(28);
        processTable.setShowGrid(false);
        processTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        processTable.setTransferHandler(null);
        processTable.getTableHeader().setReorderingAllowed(false);
        int[] widths = {34, 65, 65, 62, 79, 92, 95, 95, 85, 180};
        for (int i = 0; i < widths.length; i++) processTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        processTable.getColumnModel().getColumn(0).setMinWidth(34);
        processTable.getColumnModel().getColumn(0).setMaxWidth(34);
        processTable.setDefaultRenderer(Icon.class, new IconRenderer());
        processTable.setDefaultRenderer(Double.class, new NumberRenderer(true));
        processTable.setDefaultRenderer(Long.class, new NumberRenderer(false));
        processTable.setDefaultRenderer(String.class, new PlainRenderer());
        tableScroll = new JScrollPane(processTable);
        mainPanel.add(tableScroll, BorderLayout.CENTER);
        tableScroll.getViewport().addChangeListener(e -> captureVisibleRows());
        sorter.addRowSorterListener(e -> { if (!applying) { captureVisibleRows(); updateCount(); updateDetails(); } });
        processTable.getSelectionModel().addListSelectionListener(e -> { if (!applying && !e.getValueIsAdjusting()) updateDetails(); });

        details = new JTextArea(3, 1);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        details.setOpaque(false);
        details.setTransferHandler(null);
        details.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        sampleLabel = new JLabel(text("Waiting for first sample", "等待首次采样"));
        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        details.setText(text("Select a process to see read-only details. Command lines and environment values are not collected.", "选择进程可查看只读详情，不采集命令行或环境变量。"));
        bottom.add(details, BorderLayout.CENTER);
        bottom.add(sampleLabel, BorderLayout.SOUTH);
        mainPanel.add(bottom, BorderLayout.SOUTH);
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applyFilter(); }
            public void removeUpdate(DocumentEvent e) { applyFilter(); }
            public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });
        filter.addActionListener(e -> applyFilter());
        cpuButton.addActionListener(e -> sortColumn(4));
        cumulativeCpuButton.addActionListener(e -> sortColumn(5));
        memButton.addActionListener(e -> sortColumn(8));
        perProc.addActionListener(e -> changeCpuScale(true));
        perSystem.addActionListener(e -> changeCpuScale(false));
        mainPanel.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                if (mainPanel.isShowing()) captureVisibleRows();
                else visibleIdentities = Set.of();
            }
        });
        mainPanel.revalidate();
        mainPanel.repaint();
    }

    private static String[] columnNames() {
        return new String[] { text("Icon", "图标"), "PID", "PPID", text("Threads", "线程"),
                text("CPU %", "CPU %"), text("Lifetime %", "累计 %"), "VSZ", "RSS",
                text("Memory %", "内存 %"), text("Process name", "进程名称") };
    }

    private void sortColumn(int col) {
        sorter.setSortKeys(List.of(new RowSorter.SortKey(col, SortOrder.DESCENDING)));
    }

    private void applyFilter() {
        String q = search.getText().strip().toLowerCase(Locale.ROOT);
        int kind = filter.getSelectedIndex();
        sorter.setRowFilter(new RowFilter<>() {
            @Override public boolean include(Entry<? extends ProcessTableModel, ? extends Integer> entry) {
                ProcessRow row = model.rows.get(entry.getIdentifier());
                ProcessSample s = row.sample;
                boolean nameMatches = q.isEmpty() || s.name.toLowerCase(Locale.ROOT).contains(q) || Integer.toString(s.id.pid).contains(q);
                if (!nameMatches) return false;
                return switch (kind) {
                    case 1 -> row.recentCpu != null && row.recentCpu > 0;
                    case 2 -> s.rss >= 100_000_000L;
                    case 3 -> row.recentCpu == null;
                    default -> true;
                };
            }
        });
        updateCount();
        captureVisibleRows();
        updateDetails();
    }

    private void updateCount() {
        if (countLabel != null) countLabel.setText(processTable.getRowCount() + " / " + model.getRowCount()
                + " " + text("processes", "个进程"));
    }

    private void captureVisibleRows() {
        if (model == null || tableScroll == null || !mainPanel.isShowing() || processTable.getRowCount() == 0) {
            visibleIdentities = Set.of(); return;
        }
        Rectangle r = tableScroll.getViewport().getViewRect();
        int first = processTable.rowAtPoint(new Point(0, r.y));
        int last = processTable.rowAtPoint(new Point(0, Math.max(r.y, r.y + r.height - 1)));
        if (first < 0) { visibleIdentities = Set.of(); return; }
        if (last < 0) last = processTable.getRowCount() - 1;
        LinkedHashSet<ProcessIdentity> set = new LinkedHashSet<>();
        for (int v = first; v <= last && v < first + MAX_VISIBLE_ROWS; v++) {
            int m = processTable.convertRowIndexToModel(v);
            if (m >= 0 && m < model.rows.size()) set.add(model.rows.get(m).sample.id);
        }
        visibleIdentities = Collections.unmodifiableSet(set);
    }

    private ProcessIdentity selectedIdentity() {
        int v = processTable.getSelectedRow();
        if (v < 0) return null;
        int m = processTable.convertRowIndexToModel(v);
        if (m < 0 || m >= model.rows.size()) return null;
        ProcessIdentity id = model.rows.get(m).sample.id;
        return id.valid() ? id : null;
    }

    private void restoreSelection(ProcessIdentity identity) {
        processTable.clearSelection();
        if (identity == null || !identity.valid()) return;
        int found = model.indexOf(identity);
        if (found >= 0) {
            int view = processTable.convertRowIndexToView(found);
            if (view >= 0) processTable.setRowSelectionInterval(view, view);
        }
    }

    private void changeCpuScale(boolean perCore) {
        ProcessIdentity selected = selectedIdentity();
        applying = true;
        try { model.setPerCore(perCore); restoreSelection(selected); }
        finally { applying = false; }
        captureVisibleRows();
        updateDetails();
    }

    private void updateDetails() {
        if (details == null) return;
        int v = processTable.getSelectedRow();
        if (v < 0) {
            details.setText(text("Select a process to see read-only details. Command lines and environment values are not collected.",
                    "选择进程可查看只读详情，不采集命令行或环境变量。"));
            return;
        }
        int m = processTable.convertRowIndexToModel(v);
        if (m < 0 || m >= model.rows.size()) return;
        ProcessRow row = model.rows.get(m);
        ProcessSample s = row.sample;
        details.setText(s.name + "   ·   PID " + s.id.pid + "   ·   PPID " + s.parentPid + "   ·   "
                + text("Started: ", "启动时间：") + date(s.id.startTime) + "\n"
                + text("State: ", "状态：") + s.state + "   ·   " + text("Threads: ", "线程：") + s.threads
                + "   ·   CPU " + percent(model.scaled(row.recentCpu)) + "   ·   RSS " + bytes(s.rss) + "   ·   VSZ " + bytes(s.vsz)
                + "\n" + text("CPU may be unknown until two samples of the same process are available.", "同一进程需要至少两次采样才能计算实时 CPU 占用。"));
        details.setCaretPosition(0);
    }

    private static String date(long ms) {
        if (ms <= 0) return "—";
        try {
            return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms));
        } catch (Exception ignored) { return "—"; }
    }

    // OSHI and file/icon work never run on the EDT.
    private void sample() {
        try {
            long now = System.nanoTime();
            long generation = SamplingService.generation(PAGE_ID);
            Map<ProcessIdentity, Counters> baseline = baselineFor(prior, priorGeneration, generation, now - priorAt);
            Map<ProcessIdentity, Counters> next = new HashMap<>();
            int cores = Math.max(1, App.si.getHardware().getProcessor().getLogicalProcessorCount());
            long memory = App.si.getHardware().getMemory().getTotal();
            List<ProcessRow> rows = new ArrayList<>();
            Set<ProcessIdentity> visible = visibleIdentities;
            int remainingIconLookups = MAX_ICON_LOOKUPS;
            boolean windows = PlatformEnum.getCurrentPlatform() == PlatformEnum.WINDOWS;
            for (OSProcess p : App.si.getOperatingSystem().getProcesses(null, null, 0)) {
                ProcessSample s;
                try {
                    int pid = p.getProcessID();
                    if (windows && pid <= 0) continue;
                    ProcessIdentity id = new ProcessIdentity(pid, p.getStartTime());
                    Counters c = new Counters(p.getKernelTime(), p.getUserTime(), p.getUpTime());
                    s = new ProcessSample(id, p.getParentProcessID(), p.getThreadCount(), plain(p.getName()),
                            p.getVirtualSize(), p.getResidentMemory(), plain(String.valueOf(p.getState())), c);
                } catch (RuntimeException ignored) { continue; } // a disappearing/protected process must not break sampling
                Double recentCpu = cpuBetween(s.id, s.counters, baseline);
                Double lifetimeCpu = lifetime(s.counters);
                if (s.id.valid()) next.put(s.id, s.counters);
                Icon icon = null;
                if (visible.contains(s.id)) {
                    try {
                        String path = p.getPath(); // only on-screen rows need an executable path for their icon
                        if (path != null && !path.isBlank()) {
                            Optional<Icon> cached = iconCache.get(path);
                            if (cached == null && remainingIconLookups > 0) {
                                remainingIconLookups--;
                                cached = Optional.ofNullable(loadIcon(path));
                                iconCache.put(path, cached);
                                while (iconCache.size() > MAX_ICON_CACHE) iconCache.remove(iconCache.keySet().iterator().next());
                            }
                            if (cached != null) icon = cached.orElse(null);
                        }
                    } catch (RuntimeException ignored) { /* generic icon fallback */ }
                }
                Double mem = memory > 0 && s.rss >= 0 ? 100d * s.rss / memory : null;
                rows.add(new ProcessRow(s, recentCpu, lifetimeCpu, mem, icon));
            }
            prior = next;
            priorAt = now;
            priorGeneration = generation;
            List<ProcessRow> snapshot = List.copyOf(rows);
            long timestamp = System.currentTimeMillis();
            SamplingService.publish(PAGE_ID, () -> applySnapshot(snapshot, cores, timestamp));
        } catch (RuntimeException e) {
            // Do not log process paths, command lines, or environment values.
            SamplingService.publish(PAGE_ID, () -> sampleLabel.setText(text("Refresh failed; showing previous sample. Retry when ready.",
                    "刷新失败，仍显示上一次采样数据，请稍后重试。")));
            throw new IllegalStateException("Process snapshot unavailable");
        }
    }

    private void applySnapshot(List<ProcessRow> rows, int cores, long timestamp) {
        ProcessIdentity identity = selectedIdentity();
        applying = true;
        processTable.getSelectionModel().setValueIsAdjusting(true);
        try {
            model.replace(rows, cores);
            restoreSelection(identity);
            lastSampleAt = timestamp;
            sampleLabel.setText(text("Last updated: ", "更新于：") + date(lastSampleAt)
                    + "   ·   " + text("Read-only • CPU over the sampling interval", "只读 · CPU 为采样间隔占用"));
        } finally {
            processTable.getSelectionModel().setValueIsAdjusting(false);
            applying = false;
        }
        captureVisibleRows();
        updateCount();
        updateDetails();
    }

    private static Icon loadIcon(String executable) {
        try {
            // Never attempt UNC/network-style paths; leave unusual/unavailable icons generic.
            if (executable.startsWith("\\") || executable.startsWith("//")) return null;
            Path path = Path.of(executable);
            if (!path.isAbsolute() || !path.toFile().exists()) return null;
            File iconFile = path.toFile();
            // On macOS ask Finder for the enclosing .app icon rather than parsing an arbitrary plist or ICNS.
            for (Path parent = path.getParent(); parent != null; parent = parent.getParent()) {
                if (parent.getFileName() != null && parent.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".app")) {
                    iconFile = parent.toFile(); break;
                }
            }
            return FileSystemView.getFileSystemView().getSystemIcon(iconFile, 24, 24);
        } catch (RuntimeException ignored) { return null; }
    }

    static String plain(String value) {
        if (value == null || value.isBlank()) return "—";
        StringBuilder safe = new StringBuilder();
        value.codePoints().limit(256).forEach(c -> safe.appendCodePoint(Character.isISOControl(c) ? 0xfffd : c));
        return safe.toString();
    }

    record ProcessIdentity(int pid, long startTime) { boolean valid() { return pid >= 0 && startTime > 0; } }
    record Counters(long kernel, long user, long uptime) {}
    record ProcessSample(ProcessIdentity id, int parentPid, int threads, String name, long vsz, long rss, String state, Counters counters) {}
    record ProcessRow(ProcessSample sample, Double recentCpu, Double lifetimeCpu, Double memoryPct, Icon icon) {}

    static Map<ProcessIdentity, Counters> baselineFor(Map<ProcessIdentity, Counters> prior, long priorGeneration, long generation, long elapsedNanos) {
        return generation >= 0 && priorGeneration == generation && elapsedNanos >= 0 && elapsedNanos <= MAX_SAMPLE_GAP_NS ? prior : Map.of();
    }

    // Ratios are raw one-logical-core values (1.0 == 100%). Never substitute lifetime load for a missing delta.
    static Double cpuBetween(ProcessIdentity identity, Counters now, Map<ProcessIdentity, Counters> baseline) {
        Counters before = baseline.get(identity);
        if (!identity.valid() || before == null || now.uptime <= before.uptime || before.uptime < 0 ||
                now.kernel < before.kernel || now.user < before.user || before.kernel < 0 || before.user < 0) return null;
        double ratio = ((double) now.kernel - before.kernel + (double) now.user - before.user) / (now.uptime - before.uptime);
        return Double.isFinite(ratio) && ratio >= 0 ? ratio : null;
    }
    static Double lifetime(Counters c) {
        if (c.uptime <= 0 || c.kernel < 0 || c.user < 0) return null;
        double r = ((double) c.kernel + c.user) / c.uptime;
        return Double.isFinite(r) && r >= 0 ? r : null;
    }
    static String percent(Double value) { return value == null || !Double.isFinite(value) ? "—" : String.format(Locale.getDefault(), "%.1f%%", value); }
    static String bytes(long value) { return value < 0 ? "—" : FormatUtil.formatBytes(value); }

    static final class ProcessTableModel extends AbstractTableModel {
        private final String[] columns;
        private List<ProcessRow> rows = List.of();
        private int cores = 1;
        private boolean perCore;
        ProcessTableModel(String[] columns, boolean perCore) { this.columns = columns.clone(); this.perCore = perCore; }
        void replace(List<ProcessRow> snapshot, int cores) { this.rows = List.copyOf(snapshot); this.cores = Math.max(1, cores); fireTableDataChanged(); }
        void setPerCore(boolean perCore) { if (this.perCore != perCore) { this.perCore = perCore; fireTableDataChanged(); } }
        Double scaled(Double ratio) { return ratio == null ? null : ratio * 100 / (perCore ? 1 : cores); }
        int indexOf(ProcessIdentity identity) {
            if (identity == null || !identity.valid()) return -1;
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).sample.id.equals(identity)) return i;
            return -1;
        }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int i) { return columns[i]; }
        @Override public boolean isCellEditable(int row, int col) { return false; }
        @Override public Class<?> getColumnClass(int c) {
            return switch (c) {
                case 0 -> Icon.class;
                case 1, 2, 3 -> Integer.class;
                case 4, 5, 8 -> Double.class;
                case 6, 7 -> Long.class;
                default -> String.class;
            };
        }
        @Override public Object getValueAt(int row, int col) {
            ProcessRow r = rows.get(row);
            ProcessSample s = r.sample;
            return switch (col) {
                case 0 -> r.icon; case 1 -> s.id.pid; case 2 -> s.parentPid; case 3 -> s.threads;
                case 4 -> scaled(r.recentCpu); case 5 -> scaled(r.lifetimeCpu); case 6 -> s.vsz >= 0 ? s.vsz : null;
                case 7 -> s.rss >= 0 ? s.rss : null; case 8 -> r.memoryPct; case 9 -> s.name;
                default -> null;
            };
        }
    }
    private static final class PlainRenderer extends DefaultTableCellRenderer {
        PlainRenderer() { putClientProperty("html.disable", true); }
    }
    private static final class NumberRenderer extends DefaultTableCellRenderer {
        private final boolean percentage;
        NumberRenderer(boolean percentage) { this.percentage = percentage; setHorizontalAlignment(SwingConstants.RIGHT); }
        @Override protected void setValue(Object value) {
            setText(value == null ? "—" : percentage ? percent(((Number) value).doubleValue()) : bytes(((Number) value).longValue()));
        }
    }
    private static final class IconRenderer extends DefaultTableCellRenderer {
        IconRenderer() { setHorizontalAlignment(SwingConstants.CENTER); }
        @Override protected void setValue(Object value) {
            setText("");
            setIcon(value instanceof Icon i ? i : UIManager.getIcon("FileView.fileIcon"));
        }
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
		mainPanel.setLayout(new GridLayoutManager(2, 1, new Insets(20, 20, 20, 20), -1, -1));
		final JScrollPane scrollPane1 = new JScrollPane();
		mainPanel.add(scrollPane1, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
		processTable = new JTable();
		scrollPane1.setViewportView(processTable);
		final JPanel panel1 = new JPanel();
		panel1.setLayout(new GridLayoutManager(1, 8, new Insets(0, 0, 10, 0), -1, -1));
		mainPanel.add(panel1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
		final JLabel label1 = new JLabel();
		label1.setText("Sort by: ");
		panel1.add(label1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		final Spacer spacer1 = new Spacer();
		panel1.add(spacer1, new GridConstraints(0, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
		final JLabel label2 = new JLabel();
		label2.setText("CPU %: ");
		panel1.add(label2, new GridConstraints(0, 5, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		cpuButton = new JRadioButton();
		cpuButton.setText("CPU %");
		panel1.add(cpuButton, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		cumulativeCpuButton = new JRadioButton();
		cumulativeCpuButton.setText("Cumulative CPU");
		panel1.add(cumulativeCpuButton, new GridConstraints(0, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		memButton = new JRadioButton();
		memButton.setText("Memory %");
		panel1.add(memButton, new GridConstraints(0, 3, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		perProc = new JRadioButton();
		perProc.setText("of one Processor");
		panel1.add(perProc, new GridConstraints(0, 6, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
		perSystem = new JRadioButton();
		perSystem.setText("of System");
		panel1.add(perSystem, new GridConstraints(0, 7, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
	}

	/**
	 * @noinspection ALL
	 */
	public JComponent $$$getRootComponent$$$() {
		return mainPanel;
	}

}
