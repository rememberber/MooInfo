package com.luoboduner.moo.info.ui.form;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.Style;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.HardwarePresentation;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import com.luoboduner.moo.info.util.ScrollUtil;
import lombok.Getter;
import oshi.hardware.PowerSource;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;

/**
 * NetworkForm
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/21.
 */
@Getter
public class PowerSourceForm {
    private JPanel mainPanel;
    private JPanel powerBasePanel;
    private JPanel powerInfoPanel;
    private JTextPane powerInfoTextPane;
    private JScrollPane scrollPane;

    private static PowerSourceForm powerSourceForm;
    private final List<BatteryCard> cards = new ArrayList<>();
    private List<String> topology = null;
    private String displayedDetails = null;
    private boolean uiInitialized;

    public static synchronized PowerSourceForm getInstance() {
        if (powerSourceForm == null) powerSourceForm = new PowerSourceForm();
        return powerSourceForm;
    }

    public static void init() {
        EdtUtil.runAndWait(() -> getInstance().initUi());
        SamplingService.register("power", 10_000, PowerSourceForm::samplePower);
    }

    private void initUi() {
        if (uiInitialized) return;
        uiInitialized = true;
        ScrollUtil.smoothPane(scrollPane);
        powerBasePanel.setLayout(new BoxLayout(powerBasePanel, BoxLayout.Y_AXIS));
        powerInfoTextPane.setContentType("text/html; charset=utf-8");
        powerInfoTextPane.setEditable(false);
        JLabel loading = new JLabel(I18n.text("Reading power sources…", "正在读取电源信息…"));
        loading.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        powerBasePanel.add(loading);
    }

    private static void samplePower() {
        // Snapshot every value in the worker. Do not use OSHI objects on the EDT.
        try {
            List<BatteryInfo> sources = App.si.getHardware().getPowerSources().stream()
                    .map(BatteryInfo::from).toList();
            SamplingService.publish("power", () -> getInstance().applyPowerInfo(sources));
        } catch (RuntimeException | LinkageError ignored) {
            SamplingService.publish("power", () -> getInstance().showReadFailure());
            throw ignored;
        }
    }

    private void showReadFailure() {
        if (topology == null) {
            powerBasePanel.removeAll();
            JLabel failed = new JLabel(I18n.text("Power information could not be read", "无法读取电源信息"));
            failed.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            powerBasePanel.add(failed);
            powerBasePanel.revalidate();
            powerBasePanel.repaint();
        }
        ScrollUtil.setTextAtTop(powerInfoTextPane, "<b>" + HardwarePresentation.html(
                I18n.text("Reading failed. Previous measurements may be stale.", "读取失败，之前的数据可能已过时。")) + "</b>");
        displayedDetails = null;
    }

    void applyPowerInfo(List<BatteryInfo> sources) {
        initUi();
        List<String> keys = sources.stream().map(BatteryInfo::title).toList();
        if (!Objects.equals(topology, keys)) {
            topology = keys;
            cards.clear();
            powerBasePanel.removeAll();
            if (sources.isEmpty()) {
                JLabel empty = new JLabel(I18n.text("No battery or UPS detected", "未检测到电池或 UPS"));
                empty.setBorder(BorderFactory.createEmptyBorder(18, 14, 18, 14));
                Style.emphaticTitleFont(empty);
                empty.setAlignmentX(Component.LEFT_ALIGNMENT);
                powerBasePanel.add(empty);
            } else {
                for (int i = 0; i < sources.size(); i++) {
                    BatteryCard card = new BatteryCard();
                    cards.add(card);
                    powerBasePanel.add(card.panel);
                }
            }
            powerBasePanel.revalidate();
            powerBasePanel.repaint();
        }
        for (int i = 0; i < sources.size(); i++) cards.get(i).update(sources.get(i));
        String details = powerInfoText(sources);
        if (!details.equals(displayedDetails)) {
            displayedDetails = details;
            int caret = Math.min(powerInfoTextPane.getCaretPosition(), powerInfoTextPane.getDocument().getLength());
            powerInfoTextPane.setText(details);
            powerInfoTextPane.setCaretPosition(Math.min(caret, powerInfoTextPane.getDocument().getLength()));
        }
    }

    record BatteryInfo(String title, String device, double remainingRatio, String state, String capacity,
                       String health, String time, String temperature, String cycles,
                       String manufacturer, String chemistry, String manufactureDate, String power, String voltage) {
        static BatteryInfo from(PowerSource source) {
            String name = HardwarePresentation.text(source.getName());
            String device = HardwarePresentation.text(source.getDeviceName());
            String state = source.isCharging() ? I18n.text("Charging", "正在充电")
                    : source.isPowerOnLine() ? I18n.text("AC connected", "已连接外接电源")
                    : source.isDischarging() ? I18n.text("Discharging", "正在放电") : HardwarePresentation.unavailable();
            String current = HardwarePresentation.capacity(source.getCurrentCapacity(), source.getCapacityUnits(), source.getMaxCapacity() > 0);
            String max = HardwarePresentation.capacity(source.getMaxCapacity(), source.getCapacityUnits(), false);
            String design = HardwarePresentation.capacity(source.getDesignCapacity(), source.getCapacityUnits(), false);
            String capacity = I18n.text("Current", "当前") + " " + current + " / "
                    + I18n.text("Max", "满充") + " " + max + " / " + I18n.text("Design", "设计") + " " + design;
            String time = source.isDischarging() && !source.isCharging() && !source.isPowerOnLine()
                    ? HardwarePresentation.remaining(source.getTimeRemainingEstimated()) : HardwarePresentation.unavailable();
            // Some operating systems return zero for an unknown cycle count.
            String cycles = source.getCycleCount() > 0 ? String.valueOf(source.getCycleCount()) : HardwarePresentation.unavailable();
            double usage = source.getPowerUsageRate();
            return new BatteryInfo(name, device, source.getRemainingCapacityPercent(), state, capacity,
                    HardwarePresentation.batteryHealth(source.getMaxCapacity(), source.getDesignCapacity(), source.getCapacityUnits()),
                    time, HardwarePresentation.temperature(source.getTemperature()), cycles,
                    HardwarePresentation.text(source.getManufacturer()), HardwarePresentation.text(source.getChemistry()),
                    HardwarePresentation.text(source.getManufactureDate()),
                    usage == -1 ? HardwarePresentation.unavailable() : HardwarePresentation.positiveMeasure(Math.abs(usage), "mW"), HardwarePresentation.positiveMeasure(source.getVoltage(), "V"));
        }
    }

    private static final class BatteryCard {
        final JPanel panel = new JPanel();
        final JLabel title = label();
        final JProgressBar progress = new JProgressBar(0, 100);
        final JLabel state = label();
        final Icon normalStatus=SidebarIconPalette.pageIcon("icons/indicator_light.svg",10);
        final Icon positiveStatus=SidebarIconPalette.positiveStatus("icons/indicator_light.svg",10);
        final JTextArea capacity = wrappingText();
        final JTextArea metrics = wrappingText();

        BatteryCard() {
            panel.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
            panel.setAlignmentX(Component.LEFT_ALIGNMENT);
            Style.emphaticTitleFont(title);
            for (JComponent component : List.of(title, state, progress, capacity, metrics)) {
                component.setAlignmentX(Component.LEFT_ALIGNMENT);
                panel.add(component);
                panel.add(Box.createVerticalStrut(5));
            }
            progress.setStringPainted(true);
            state.setIcon(normalStatus);
            progress.setPreferredSize(new Dimension(200, 24));
            progress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        }
        private static JTextArea wrappingText() {
            JTextArea text = new JTextArea(2, 24);
            text.setLineWrap(true);
            text.setWrapStyleWord(true);
            text.setEditable(false);
            text.setOpaque(false);
            text.setBorder(BorderFactory.createEmptyBorder());
            text.setFont(UIManager.getFont("Label.font"));
            text.setForeground(UIManager.getColor("Label.foreground"));
            text.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
            return text;
        }
        private static JLabel label() {
            JLabel label = new JLabel();
            label.putClientProperty("html.disable", true);
            return label;
        }
        void update(BatteryInfo info) {
            title.setText(info.title());
            String amount = HardwarePresentation.percent(info.remainingRatio());
            boolean valid = Double.isFinite(info.remainingRatio()) && info.remainingRatio() >= 0 && info.remainingRatio() <= 1;
            progress.setIndeterminate(false);
            progress.setValue(valid ? (int) Math.round(info.remainingRatio() * 100) : 0);
            progress.setString(amount);
            progress.setVisible(valid);
            state.setText(amount + " · " + info.state());
            boolean connected=I18n.text("Charging","正在充电").equals(info.state())||I18n.text("AC connected","已连接外接电源").equals(info.state());
            state.setIcon(connected?positiveStatus:normalStatus);
            capacity.setText(info.capacity());
            metrics.setText(I18n.text("Health", "健康估算") + ": " + info.health() + "   "
                    + I18n.text("Temperature", "温度") + ": " + info.temperature() + "   "
                    + I18n.text("Cycles", "循环次数") + ": " + info.cycles());
        }
    }

    public static String getPowerInfoText(List<PowerSource> sources) {
        return powerInfoText(sources.stream().map(BatteryInfo::from).toList());
    }

    static String powerInfoText(List<BatteryInfo> sources) {
        if (sources.isEmpty()) {
            return "<b>" + HardwarePresentation.html(I18n.text("No battery or UPS detected", "未检测到电池或 UPS"))
                    + "</b><br/>" + HardwarePresentation.html(I18n.text(
                    "Desktop computers normally have no battery. Battery charge, health and remaining runtime are not available.",
                    "台式电脑通常没有电池，因此无法显示电量、电池健康或剩余续航。"));
        }
        StringBuilder result = new StringBuilder();
        for (BatteryInfo info : sources) {
            if (!result.isEmpty()) result.append("<br/>");
            HardwarePresentation.field(result, I18n.text("Power source", "电源"), info.title());
            HardwarePresentation.field(result, I18n.text("Device", "设备"), info.device());
            HardwarePresentation.field(result, I18n.text("Charge", "电量"), HardwarePresentation.percent(info.remainingRatio()));
            HardwarePresentation.field(result, I18n.text("Power state", "供电状态"), info.state());
            HardwarePresentation.field(result, I18n.text("Capacity", "容量"), info.capacity());
            HardwarePresentation.field(result, I18n.text("Capacity health estimate", "容量健康估算"), info.health());
            HardwarePresentation.field(result, I18n.text("Estimated remaining time (h:mm)", "预计剩余时间（小时:分钟）"), info.time());
            HardwarePresentation.field(result, I18n.text("Temperature", "温度"), info.temperature());
            HardwarePresentation.field(result, I18n.text("Cycle count", "循环次数"), info.cycles());
            HardwarePresentation.field(result, I18n.text("Manufacturer", "厂商"), info.manufacturer());
            HardwarePresentation.field(result, I18n.text("Chemistry", "化学类型"), info.chemistry());
            HardwarePresentation.field(result, I18n.text("Manufacture date", "生产日期"), info.manufactureDate());
            HardwarePresentation.field(result, I18n.text("Power rate (magnitude)", "功率（绝对值）"), info.power());
            HardwarePresentation.field(result, I18n.text("Voltage", "电压"), info.voltage());
            HardwarePresentation.field(result, I18n.text("Serial number", "序列号"), HardwarePresentation.hidden());
            result.append("<br/>");
        }
        return result.toString();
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
        panel1.setLayout(new GridLayoutManager(2, 1, new Insets(0, 0, 0, 0), -1, -1));
        scrollPane.setViewportView(panel1);
        powerBasePanel = new JPanel();
        powerBasePanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel1.add(powerBasePanel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        powerInfoPanel = new JPanel();
        powerInfoPanel.setLayout(new GridLayoutManager(1, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(powerInfoPanel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        powerInfoTextPane = new JTextPane();
        powerInfoTextPane.setEditable(true);
        powerInfoPanel.add(powerInfoTextPane, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
