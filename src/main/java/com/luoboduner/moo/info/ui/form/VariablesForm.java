package com.luoboduner.moo.info.ui.form;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import lombok.Getter;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import java.util.*;

/** Read-only environment and Java property inspection. Values are always masked in the tables. */
@Getter
public class VariablesForm {
    private static final String PAGE_ID = "variables";
    private static final int MAX_PREVIEW = 8192;
    private static VariablesForm variablesForm;
    private JPanel mainPanel;
    private JTable sysEnvVarTable;
    private JTable javaPropsTable;
    private JLabel sysEnvLabel;
    private JLabel javaPropLabel;
    private JTabbedPane tabs;
    private JTextField search;
    private JTextArea valuePreview;
    private JLabel status;
    private JLabel count;
    private JButton reveal;
    private JButton copyKey;
    private JButton copyValue;
    private VariableModel environmentModel;
    private VariableModel propertiesModel;
    private TableRowSorter<VariableModel> environmentSorter;
    private TableRowSorter<VariableModel> propertiesSorter;
    private Selection revealedSelection;
    private boolean initialized;
    private boolean applying;

    public static synchronized VariablesForm getInstance() {
        if (variablesForm == null) variablesForm = new VariablesForm();
        return variablesForm;
    }

    public static void init() {
        EdtUtil.run(() -> {
            VariablesForm form = getInstance();
            if (form.initialized) return;
            form.initialized = true;
            form.initUi();
            SamplingService.register(PAGE_ID, 0, form::sample);
        });
    }

    private static String text(String en, String zh) { return I18n.text(en, zh); }

    private void initUi() {
        mainPanel.removeAll();
        mainPanel.setLayout(new BorderLayout(0, 8));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        String[] columns = { text("Key", "名称"), text("Value", "值") };
        String masked = text("•••••••• (hidden)", "••••••••（已隐藏）");
        environmentModel = new VariableModel(columns, masked);
        propertiesModel = new VariableModel(columns, masked);
        environmentSorter = configureTable(sysEnvVarTable, environmentModel);
        propertiesSorter = configureTable(javaPropsTable, propertiesModel);

        sysEnvLabel.setText(text("Environment", "环境变量"));
        javaPropLabel.setText(text("Java properties", "Java 系统属性"));
        tabs = new JTabbedPane();
        tabs.addTab(sysEnvLabel.getText(), new JScrollPane(sysEnvVarTable));
        tabs.addTab(javaPropLabel.getText(), new JScrollPane(javaPropsTable));

        search = new JTextField(19);
        search.putClientProperty("JTextField.placeholderText", text("Search key names", "搜索变量名称"));
        search.setToolTipText(text("Search key names only. Hidden values are never searched.", "仅搜索变量名称，不搜索隐藏值。"));
        search.getAccessibleContext().setAccessibleName(text("Search key names", "搜索变量名称"));
        JButton refresh = new JButton(text("Refresh", "刷新"));
        count = new JLabel(" ");
        refresh.addActionListener(e -> {
            hideValue();
            status.setText(text("Refreshing…", "正在刷新…"));
            SamplingService.refresh(PAGE_ID);
        });
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, 7, 2));
        toolbar.add(search);
        toolbar.add(refresh);
        toolbar.add(count);
        JTextArea hint = new JTextArea(text(
                "These are this MooInfo process’s environment variables and Java properties, not other processes or a system-wide list. Values are hidden by default.",
                "这里仅展示当前 MooInfo 进程的环境变量和 Java 系统属性，不是其他进程或整个系统的变量列表。所有值默认隐藏。"));
        hint.setEditable(false);
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setRows(2);
        hint.setOpaque(false);
        hint.setTransferHandler(null);
        hint.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(toolbar, BorderLayout.NORTH);
        top.add(hint, BorderLayout.CENTER);
        mainPanel.add(top, BorderLayout.NORTH);
        mainPanel.add(tabs, BorderLayout.CENTER);

        reveal = new JButton(text("Reveal selected value", "显示选中值"));
        copyKey = new JButton(text("Copy key", "复制名称"));
        copyValue = new JButton(text("Copy revealed value…", "复制已显示值…"));
        reveal.addActionListener(e -> toggleValue());
        copyKey.addActionListener(e -> {
            Selection choice = selection();
            if (choice != null) copyToClipboard(choice.key(), text("Key copied", "已复制变量名称"));
        });
        copyValue.addActionListener(e -> copyRevealedValue());
        status = new JLabel(text("Waiting for snapshot", "等待数据快照"));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING, 7, 2));
        controls.add(reveal); controls.add(copyKey); controls.add(copyValue);
        valuePreview = new JTextArea(4, 1);
        valuePreview.setEditable(false);
        valuePreview.setLineWrap(true);
        valuePreview.setWrapStyleWord(false);
        valuePreview.setTransferHandler(null); // Only the deliberate, single-row copy actions access the clipboard.
        valuePreview.setMargin(new Insets(6, 8, 6, 8));
        valuePreview.getAccessibleContext().setAccessibleName(text("Selected value (hidden by default)", "选中变量值（默认隐藏）"));
        JScrollPane previewScroll = new JScrollPane(valuePreview);
        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        bottom.add(controls, BorderLayout.NORTH);
        bottom.add(previewScroll, BorderLayout.CENTER);
        bottom.add(status, BorderLayout.SOUTH);
        mainPanel.add(bottom, BorderLayout.SOUTH);

        for (JTable table : List.of(sysEnvVarTable, javaPropsTable)) {
            table.getSelectionModel().addListSelectionListener(e -> {
                if (!applying && !e.getValueIsAdjusting()) hideValue();
            });
        }
        for (TableRowSorter<VariableModel> sorter : List.of(environmentSorter, propertiesSorter)) {
            sorter.addRowSorterListener(e -> {
                if (!applying) { hideValue(); updateCount(); }
            });
        }
        tabs.addChangeListener(e -> { hideValue(); updateCount(); });
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { applySearch(); }
            public void removeUpdate(DocumentEvent e) { applySearch(); }
            public void changedUpdate(DocumentEvent e) { applySearch(); }
        });
        // Revealed values never linger when the user switches to another MooInfo page or closes the window.
        mainPanel.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && !mainPanel.isShowing()) hideValue();
        });
        hideValue();
        updateCount();
        mainPanel.revalidate();
        mainPanel.repaint();
    }

    private TableRowSorter<VariableModel> configureTable(JTable table, VariableModel model) {
        table.setModel(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(26);
        table.setShowGrid(false);
        table.setTransferHandler(null); // no table copy/drag/export, including the masked values column
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(370);
        table.getColumnModel().getColumn(1).setPreferredWidth(210);
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.putClientProperty("html.disable", true);
        table.setDefaultRenderer(String.class, renderer);
        TableRowSorter<VariableModel> sorter = new TableRowSorter<>(model);
        sorter.setSortable(1, false); // hidden values must not be probed by sorting
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        table.setRowSorter(sorter);
        return sorter;
    }

    private void applySearch() {
        hideValue();
        String q = search.getText().strip().toLowerCase(Locale.ROOT);
        RowFilter<VariableModel, Integer> rowFilter = new RowFilter<>() {
            @Override public boolean include(Entry<? extends VariableModel, ? extends Integer> entry) {
                return entry.getModel().key(entry.getIdentifier()).toLowerCase(Locale.ROOT).contains(q);
            }
        };
        environmentSorter.setRowFilter(rowFilter);
        propertiesSorter.setRowFilter(rowFilter);
        updateCount();
    }

    private JTable activeTable() { return tabs != null && tabs.getSelectedIndex() == 1 ? javaPropsTable : sysEnvVarTable; }
    private VariableModel activeModel() { return tabs != null && tabs.getSelectedIndex() == 1 ? propertiesModel : environmentModel; }
    private Selection selection() {
        if (tabs == null || activeModel() == null) return null;
        int view = activeTable().getSelectedRow();
        if (view < 0) return null;
        int row = activeTable().convertRowIndexToModel(view);
        VariableModel model = activeModel();
        return row >= 0 && row < model.getRowCount() ? new Selection(tabs.getSelectedIndex(), model.key(row)) : null;
    }

    private VariableModel model(Selection choice) { return choice.source() == 1 ? propertiesModel : environmentModel; }
    private void updateCount() {
        if (count != null && activeModel() != null) count.setText(activeTable().getRowCount() + " / " + activeModel().getRowCount()
                + " " + text("keys", "项"));
    }

    private void hideValue() {
        boolean wasRevealed = revealedSelection != null;
        revealedSelection = null;
        if (wasRevealed && status != null) status.setText(text("Selected value hidden.", "选中值已隐藏。"));
        if (valuePreview == null) return;
        valuePreview.setText(text(
                "Values are concealed. Select one row and explicitly reveal it if needed. Copy only the intended value; clipboard contents may be visible to other apps.",
                "值已隐藏。需要时选择单个变量并明确点击显示。请仅复制所需值；剪贴板内容可能被其他应用读取。"));
        valuePreview.setCaretPosition(0);
        if (reveal == null) return;
        reveal.setText(text("Reveal selected value", "显示选中值"));
        boolean selected = selection() != null;
        reveal.setEnabled(selected);
        copyKey.setEnabled(selected);
        copyValue.setEnabled(false);
    }

    private void toggleValue() {
        Selection choice = selection();
        if (choice == null || choice.equals(revealedSelection)) { hideValue(); return; }
        String actual = model(choice).value(choice.key());
        if (actual == null) { hideValue(); return; }
        revealedSelection = choice;
        valuePreview.setText(actual.isEmpty() ? text("(empty value)", "（空值）") : previewValue(actual));
        valuePreview.setCaretPosition(0);
        reveal.setText(text("Hide selected value", "隐藏选中值"));
        copyValue.setEnabled(true);
        status.setText(actual.length() > MAX_PREVIEW ? text("Long value preview truncated. Copying deliberately includes the full selected value.",
                "较长的值仅显示部分内容；明确复制时将包括该变量的完整值。") : text("One selected value is visible. Hide it when finished.", "仅显示当前选中值，请在查看后隐藏。"));
    }

    static String previewValue(String value) {
        if (value.length() <= MAX_PREVIEW) return value;
        int end = MAX_PREVIEW;
        if (Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end) + "…";
    }

    private void copyRevealedValue() {
        Selection choice = selection();
        if (choice == null || !choice.equals(revealedSelection)) { hideValue(); return; }
        String captured = model(choice).value(choice.key());
        if (captured == null) { hideValue(); return; }
        Object[] choices = {text("Copy value", "复制值"), text("Cancel", "取消")};
        int answer = JOptionPane.showOptionDialog(mainPanel,
                text("The full value of the one selected key will be copied, even if its preview is truncated. Clipboard contents may be read by other applications. Continue?",
                        "将复制当前单个变量的完整值（包括预览中省略的内容）。其他应用可能读取剪贴板，是否继续？"),
                text("Copy selected value", "复制选中值"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[1]);
        // A modal dialog runs a nested EDT loop. Never copy a newer/stale row if sampling or selection changed.
        if (answer == 0 && choice.equals(selection()) && choice.equals(revealedSelection)
                && Objects.equals(captured, model(choice).value(choice.key()))) {
            copyToClipboard(captured, text("Selected value copied. Clear your clipboard when finished.",
                    "已复制选中值，使用后请清空剪贴板。"));
        }
    }

    private void copyToClipboard(String value, String message) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value), null);
            status.setText(message);
        } catch (IllegalStateException | HeadlessException | SecurityException ignored) {
            status.setText(text("Clipboard unavailable. No value was copied.", "剪贴板不可用，未复制任何值。"));
        }
    }

    // Snapshot both collections on the shared background sampler. Never log or export values.
    private void sample() {
        try {
            Map<String, String> env = Map.copyOf(System.getenv());
            Map<String, String> props = new HashMap<>();
            Properties properties = System.getProperties();
            synchronized (properties) {
                for (String key : properties.stringPropertyNames()) {
                    String value = properties.getProperty(key);
                    if (value != null) props.put(key, value);
                }
            }
            Map<String, String> javaProps = Map.copyOf(props);
            SamplingService.publish(PAGE_ID, () -> applySnapshot(env, javaProps));
        } catch (RuntimeException ignored) {
            SamplingService.publish(PAGE_ID, () -> {
                hideValue();
                status.setText(text("Snapshot unavailable. Previous values remain hidden.", "暂时无法读取快照，原有值仍保持隐藏。"));
            });
            throw new IllegalStateException("Variable snapshot unavailable");
        }
    }

    private void applySnapshot(Map<String, String> env, Map<String, String> javaProps) {
        applying = true;
        try {
            hideValue();
            sysEnvVarTable.clearSelection();
            javaPropsTable.clearSelection();
            environmentModel.replace(env);
            propertiesModel.replace(javaProps);
        } finally { applying = false; }
        hideValue();
        updateCount();
        status.setText(text("Snapshot updated. All values are hidden.", "快照已更新，所有值均已隐藏。"));
    }

    // Preserve older callers as asynchronous manual-refresh aliases; no real values are read on the EDT.
    public static void initSysEnvVarTable() { SamplingService.refresh(PAGE_ID); }
    public static void initJavaPropsTable() { SamplingService.refresh(PAGE_ID); }

    record Selection(int source, String key) {}

    /** The JTable sees keys and constant masked text only. Values stay in the private snapshot. */
    static final class VariableModel extends AbstractTableModel {
        private final String[] columns;
        private final String mask;
        private Map<String, String> snapshot = Map.of();
        private List<String> keys = List.of();
        VariableModel(String[] columns, String mask) { this.columns = columns.clone(); this.mask = mask; }
        void replace(Map<String, String> values) {
            snapshot = Map.copyOf(values);
            ArrayList<String> sorted = new ArrayList<>(values.keySet());
            sorted.sort(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
            keys = List.copyOf(sorted);
            fireTableDataChanged();
        }
        String key(int row) { return keys.get(row); }
        String value(String key) { return snapshot.get(key); }
        @Override public int getRowCount() { return keys.size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int c) { return columns[c]; }
        @Override public Class<?> getColumnClass(int c) { return String.class; }
        @Override public boolean isCellEditable(int row, int col) { return false; }
        @Override public Object getValueAt(int row, int col) { return col == 0 ? key(row) : mask; }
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
        final JPanel panel1 = new JPanel();
        panel1.setLayout(new GridLayoutManager(4, 1, new Insets(20, 20, 20, 20), -1, -1));
        mainPanel.add(panel1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(1, 2, new Insets(10, 0, 0, 0), -1, -1));
        panel1.add(panel2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        sysEnvLabel = new JLabel();
        sysEnvLabel.setText("System environment variables");
        panel2.add(sysEnvLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel2.add(spacer1, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JScrollPane scrollPane1 = new JScrollPane();
        panel1.add(scrollPane1, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        sysEnvVarTable = new JTable();
        scrollPane1.setViewportView(sysEnvVarTable);
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new GridLayoutManager(1, 2, new Insets(10, 0, 0, 0), -1, -1));
        panel1.add(panel3, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        javaPropLabel = new JLabel();
        javaPropLabel.setText("Java properties");
        panel3.add(javaPropLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer2 = new Spacer();
        panel3.add(spacer2, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JScrollPane scrollPane2 = new JScrollPane();
        panel1.add(scrollPane2, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        javaPropsTable = new JTable();
        scrollPane2.setViewportView(javaPropsTable);
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
