package com.luoboduner.moo.info.ui.form;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.HardwarePresentation;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.ScrollUtil;
import lombok.Getter;
import oshi.hardware.UsbDevice;

import javax.swing.*;
import java.awt.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * UsbForm
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/12.
 */
@Getter
public class UsbForm {

    private static UsbForm usbForm;
    private JPanel mainPanel;
    private JTextPane infoPane;
    private JTextField searchField;
    private JTree deviceTree;
    private JLabel statusLabel;
    private List<UsbInfo> devices = List.of();
    private boolean uiInitialized;
    private boolean loaded;
    private boolean stale;
    private final Map<List<String>, TreePath> visiblePaths = new HashMap<>();
    private boolean rebuilding;

    public static synchronized UsbForm getInstance() {
        if (usbForm == null) usbForm = new UsbForm();
        return usbForm;
    }

    public static void init() {
        EdtUtil.runAndWait(() -> getInstance().initUi());
        SamplingService.register("usb", 5000, UsbForm::sampleDevices);
    }

    private void initUi() {
        if (uiInitialized) return;
        uiInitialized = true;
        mainPanel.removeAll();
        mainPanel.setLayout(new BorderLayout(8, 8));
        mainPanel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel toolbar = new JPanel(new BorderLayout(8, 4));
        searchField = new JTextField(18);
        searchField.putClientProperty("JTextField.placeholderText", I18n.text("Search USB devices…", "搜索 USB 设备…"));
        searchField.getAccessibleContext().setAccessibleName(I18n.text("Search USB devices", "搜索 USB 设备"));
        toolbar.add(searchField, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton clear = new JButton(I18n.text("Clear", "清空"));
        clear.addActionListener(e -> searchField.setText(""));
        JButton refresh = new JButton(I18n.text("Refresh", "刷新"));
        refresh.addActionListener(e -> SamplingService.refresh("usb"));
        actions.add(clear);
        actions.add(refresh);
        toolbar.add(actions, BorderLayout.EAST);
        mainPanel.add(toolbar, BorderLayout.NORTH);

        deviceTree = new JTree(new DefaultMutableTreeNode(I18n.text("USB devices", "USB 设备")));
        deviceTree.setRootVisible(false);
        deviceTree.setShowsRootHandles(true);
        deviceTree.getAccessibleContext().setAccessibleName(I18n.text("USB device tree", "USB 设备树"));
        DefaultTreeCellRenderer renderer = new DefaultTreeCellRenderer();
        renderer.putClientProperty("html.disable", true);
        deviceTree.setCellRenderer(renderer);
        deviceTree.setToggleClickCount(1);
        deviceTree.getSelectionModel().setSelectionMode(javax.swing.tree.TreeSelectionModel.SINGLE_TREE_SELECTION);
        deviceTree.addTreeSelectionListener(e -> { if (!rebuilding) renderSelection(); });

        infoPane.setEditable(false);
        infoPane.setContentType("text/plain"); // Names and labels are literal, never HTML.
        infoPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        infoPane.getAccessibleContext().setAccessibleName(I18n.text("Selected USB device details", "已选 USB 设备详情"));
        JScrollPane treePane = new JScrollPane(deviceTree);
        JScrollPane details = new JScrollPane(infoPane);
        ScrollUtil.smoothPane(treePane);
        ScrollUtil.smoothPane(details);
        treePane.setMinimumSize(new Dimension(130, 120));
        details.setMinimumSize(new Dimension(160, 120));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treePane, details);
        split.setResizeWeight(.43);
        split.setDividerLocation(230);
        split.setContinuousLayout(true);
        mainPanel.add(split, BorderLayout.CENTER);

        statusLabel = new JLabel(I18n.text("Reading USB devices…", "正在读取 USB 设备…"));
        statusLabel.putClientProperty("html.disable", true);
        mainPanel.add(statusLabel, BorderLayout.SOUTH);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { rebuildTree(true); }
            public void removeUpdate(DocumentEvent e) { rebuildTree(true); }
            public void changedUpdate(DocumentEvent e) { rebuildTree(true); }
        });
        renderSelection();
    }

    private static void sampleDevices() {
        try {
            AtomicInteger remaining = new AtomicInteger(2048);
            List<UsbInfo> snapshot = App.si.getHardware().getUsbDevices(true).stream()
                    .map(device -> UsbInfo.from(device, 0, remaining)).filter(java.util.Objects::nonNull).toList();
            SamplingService.publish("usb", () -> getInstance().applyDevices(snapshot));
        } catch (RuntimeException | LinkageError e) {
            SamplingService.publish("usb", () -> {
                UsbForm form = getInstance();
                form.stale = true;
                form.statusLabel.setText(I18n.text("USB scan failed; previous results may be stale", "USB 扫描失败，之前的结果可能已过时"));
            });
            throw e;
        }
    }

    /** Immutable sanitized snapshots; omit serial numbers and unique device IDs completely. */
    record UsbInfo(String name, String vendor, String vendorId, String productId, List<UsbInfo> children) {
        UsbInfo {
            children = List.copyOf(children);
        }

        static UsbInfo from(UsbDevice device, int depth, AtomicInteger budget) {
            if (depth >= 64 || budget.getAndDecrement() <= 0) return null;
            List<UsbInfo> children = device.getConnectedDevices().stream()
                    .map(child -> from(child, depth + 1, budget)).filter(java.util.Objects::nonNull).toList();
            return new UsbInfo(HardwarePresentation.text(device.getName()),
                    HardwarePresentation.text(device.getVendor()), HardwarePresentation.text(device.getVendorId()),
                    HardwarePresentation.text(device.getProductId()), children);
        }

        String identity() { return String.join("\u001f", name, vendor, vendorId, productId); }
        boolean matches(String term) { return identity().toLowerCase(Locale.ROOT).contains(term); }
        int count() { return 1 + children.stream().mapToInt(UsbInfo::count).sum(); }
    }

    record NodeRef(List<String> key, UsbInfo device) {
        @Override public String toString() { return device.name(); }
    }

    static List<UsbInfo> filtered(List<UsbInfo> devices, String query) {
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return devices;
        ArrayList<UsbInfo> result = new ArrayList<>();
        for (UsbInfo device : devices) {
            if (device.matches(term)) result.add(device);
            else {
                List<UsbInfo> matches = filtered(device.children(), term);
                if (!matches.isEmpty()) result.add(new UsbInfo(device.name(), device.vendor(), device.vendorId(), device.productId(), matches));
            }
        }
        return List.copyOf(result);
    }

    void applyDevices(List<UsbInfo> snapshot) {
        initUi();
        boolean changed = !loaded || !devices.equals(snapshot);
        loaded = true;
        stale = false;
        if (changed) {
            devices = List.copyOf(snapshot);
            rebuildTree(false);
        }
        updateStatus();
    }

    private void updateStatus() {
        if (stale) {
            statusLabel.setText(I18n.text("USB scan failed; previous results may be stale", "USB 扫描失败，之前的结果可能已过时"));
            return;
        }
        if (!loaded) return;
        int total = devices.stream().mapToInt(UsbInfo::count).sum();
        int shown = filtered(devices, searchField.getText()).stream().mapToInt(UsbInfo::count).sum();
        String label = I18n.text("USB device nodes", "USB 设备节点");
        statusLabel.setText(label + ": " + shown + " / " + total);
    }

    private static List<String> pathKey(TreePath path) {
        if (path == null) return null;
        Object value = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        return value instanceof NodeRef ref ? ref.key() : null;
    }

    private void rebuildTree(boolean searchChanged) {
        if (!loaded) return;
        boolean first = visiblePaths.isEmpty();
        TreePath previousSelection = deviceTree.getSelectionPath();
        List<String> selectedKey = pathKey(previousSelection);
        Set<List<String>> expanded = new HashSet<>();
        TreePath oldRoot = new TreePath(deviceTree.getModel().getRoot());
        var paths = deviceTree.getExpandedDescendants(oldRoot);
        if (paths != null) for (TreePath path : Collections.list(paths)) {
            List<String> key = pathKey(path);
            if (key != null) expanded.add(key);
        }

        rebuilding = true;
        try {
            DefaultMutableTreeNode root = new DefaultMutableTreeNode(I18n.text("USB devices", "USB 设备"));
            visiblePaths.clear();
            addChildren(root, filtered(devices, searchField.getText()), List.of());
            deviceTree.setModel(new DefaultTreeModel(root));
            if (first || (searchChanged && !searchField.getText().isBlank())) {
                // Expand visible parents, rather than expand all unconditionally on every poll.
                for (int row = 0; row < deviceTree.getRowCount(); row++) deviceTree.expandRow(row);
            } else {
                expanded.stream().sorted(java.util.Comparator.comparingInt(List::size)).forEach(key -> {
                    TreePath path = visiblePaths.get(key);
                    if (path != null) deviceTree.expandPath(path);
                });
            }
            TreePath restored = selectedKey == null ? null : visiblePaths.get(selectedKey);
            if (restored != null) deviceTree.setSelectionPath(restored);
            else deviceTree.clearSelection();
        } finally {
            rebuilding = false;
        }
        updateStatus();
        renderSelection();
    }

    private void addChildren(DefaultMutableTreeNode parent, List<UsbInfo> children, List<String> parentKey) {
        Map<String, Integer> occurrences = new HashMap<>();
        for (UsbInfo child : children) {
            String identity = child.identity();
            ArrayList<String> keyParts = new ArrayList<>(parentKey);
            keyParts.add(identity + "\u001f" + occurrences.merge(identity, 1, Integer::sum));
            List<String> key = List.copyOf(keyParts);
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(new NodeRef(key, child));
            parent.add(node);
            visiblePaths.put(key, new TreePath(node.getPath()));
            addChildren(node, child.children(), key);
        }
    }

    private void renderSelection() {
        Object selected = deviceTree.getLastSelectedPathComponent();
        if (selected instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof NodeRef ref) {
            UsbInfo info = ref.device();
            infoPane.setText(info.name() + "\n\n" +
                    I18n.text("Vendor", "厂商") + ": " + info.vendor() + "\n" +
                    I18n.text("Vendor ID", "厂商 ID") + ": " + info.vendorId() + "\n" +
                    I18n.text("Product ID", "产品 ID") + ": " + info.productId() + "\n" +
                    I18n.text("Serial number and unique identifier", "序列号及唯一标识") + ": " + HardwarePresentation.hidden() + "\n" +
                    I18n.text("Visible child nodes", "可见子节点") + ": " + info.children().size());
        } else {
            String hint = !loaded ? I18n.text("Reading USB devices…", "正在读取 USB 设备…")
                    : devices.isEmpty() ? I18n.text("No USB devices detected", "未检测到 USB 设备")
                    : visiblePaths.isEmpty() ? I18n.text("No devices match this search", "没有符合搜索条件的设备")
                    : I18n.text("Select a device to inspect its details", "选择设备查看详情");
            infoPane.setText(hint);
        }
        infoPane.setCaretPosition(0);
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
        panel1.setLayout(new GridLayoutManager(1, 1, new Insets(20, 20, 20, 20), -1, -1));
        mainPanel.add(panel1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JScrollPane scrollPane1 = new JScrollPane();
        panel1.add(scrollPane1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        infoPane = new JTextPane();
        infoPane.setEditable(false);
        scrollPane1.setViewportView(infoPane);
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
