package com.luoboduner.moo.info.ui.form;

import cn.hutool.core.io.unit.DataSizeUtil;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.Style;
import com.luoboduner.moo.info.util.DateTimeUtil;
import com.luoboduner.moo.info.util.ScrollUtil;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.HardwarePresentation;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import lombok.Getter;
import org.apache.commons.lang3.time.DateFormatUtils;
import oshi.hardware.*;
import oshi.software.os.OperatingSystem;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.util.function.Supplier;
import java.util.List;

/**
 * DetailForm
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/12.
 */
@Getter
public class DetailForm {
    private JPanel mainPanel;
    private JTextPane osTextPane;
    private JLabel osLabel;
    private JTextPane computerTextPane;
    private JLabel computerLabel;
    private JLabel baseBoardLabel;
    private JTextPane baseBoardTextPane;
    private JTextPane cpuTextPane;
    private JLabel cpuLabel;
    private JLabel memoryLabel;
    private JTextPane memoryTextPane;
    private JTextPane storageTextPane;
    private JLabel storageLabel;
    private JTextPane graphicsCardTextPane;
    private JLabel graphicsCardLabel;
    private JLabel displayLabel;
    private JTextPane displayTextPane;
    private JTextPane soundCardTextPane;
    private JLabel soundCardLabel;
    private JTextPane networkTextPane;
    private JLabel networkLabel;
    private JTextPane powerSourceTextPane;
    private JLabel powerSourceLabel;
    private JScrollPane scrollPane;

    private boolean uiInitialized;

    private static DetailForm detailForm;

    public static synchronized DetailForm getInstance() {
        if (detailForm == null) {
            detailForm = new DetailForm();
        }
        return detailForm;
    }

    public static void init() {
        EdtUtil.runAndWait(DetailForm::initUi);
        SamplingService.register("detail", 0, DetailForm::initInfo);
    }

    private static void initUi() {
        DetailForm detailForm = getInstance();
        if (detailForm.uiInitialized) return;
        detailForm.uiInitialized = true;

        ScrollUtil.smoothPane(detailForm.scrollPane);

        Style.emphaticTitleFont(detailForm.getOsLabel());
        Style.emphaticTitleFont(detailForm.getComputerLabel());
        Style.emphaticTitleFont(detailForm.getBaseBoardLabel());
        Style.emphaticTitleFont(detailForm.getCpuLabel());
        Style.emphaticTitleFont(detailForm.getMemoryLabel());
        Style.emphaticTitleFont(detailForm.getStorageLabel());
        Style.emphaticTitleFont(detailForm.getGraphicsCardLabel());
        Style.emphaticTitleFont(detailForm.getDisplayLabel());
        Style.emphaticTitleFont(detailForm.getSoundCardLabel());
        Style.emphaticTitleFont(detailForm.getNetworkLabel());
        Style.emphaticTitleFont(detailForm.getPowerSourceLabel());

        detailForm.getOsLabel().setIcon(SidebarIconPalette.pageIcon("icons/system.svg", 22));
        detailForm.getComputerLabel().setIcon(SidebarIconPalette.pageIcon("icons/firmware.svg", 22));
        detailForm.getCpuLabel().setIcon(SidebarIconPalette.pageIcon("icons/cpu.svg", 22));
        detailForm.getMemoryLabel().setIcon(SidebarIconPalette.pageIcon("icons/memory.svg", 22));
        detailForm.getGraphicsCardLabel().setIcon(SidebarIconPalette.pageIcon("icons/graphicsCard.svg", 22));
        detailForm.getBaseBoardLabel().setIcon(SidebarIconPalette.pageIcon("icons/chip.svg", 22));
        detailForm.getStorageLabel().setIcon(SidebarIconPalette.pageIcon("icons/storage.svg", 22));
        detailForm.getDisplayLabel().setIcon(SidebarIconPalette.pageIcon("icons/display.svg", 22));
        detailForm.getSoundCardLabel().setIcon(SidebarIconPalette.pageIcon("icons/sound.svg", 22));
        detailForm.getNetworkLabel().setIcon(SidebarIconPalette.pageIcon("icons/network.svg", 22));
        detailForm.getPowerSourceLabel().setIcon(SidebarIconPalette.pageIcon("icons/battery.svg", 22));

        for (JTextPane pane : detailForm.infoPanes()) {
            pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
            pane.setContentType("text/html; charset=utf-8");
            pane.setEditable(false);
            ScrollUtil.setTextAtTop(pane, HardwarePresentation.html(I18n.text("Reading…", "读取中…")));
        }
        detailForm.osLabel.setText(I18n.text("Operating System", "操作系统"));
        detailForm.computerLabel.setText(I18n.text("Computer", "计算机"));
        detailForm.baseBoardLabel.setText(I18n.text("Baseboard", "主板"));
        detailForm.cpuLabel.setText("CPU");
        detailForm.memoryLabel.setText(I18n.text("Memory", "内存"));
        detailForm.storageLabel.setText(I18n.text("Storage", "存储"));
        detailForm.graphicsCardLabel.setText(I18n.text("Graphics Card", "显卡"));
        detailForm.displayLabel.setText(I18n.text("Display", "显示器"));
        detailForm.soundCardLabel.setText(I18n.text("Sound Card", "声卡"));
        detailForm.networkLabel.setText(I18n.text("Network", "网络"));
        detailForm.powerSourceLabel.setText(I18n.text("Power Source", "电源"));
    }

    private JTextPane[] infoPanes() {
        return new JTextPane[] {osTextPane, computerTextPane, baseBoardTextPane, cpuTextPane, memoryTextPane,
                storageTextPane, graphicsCardTextPane, displayTextPane, soundCardTextPane, networkTextPane, powerSourceTextPane};
    }

    private static String safe(Supplier<String> sample) {
        try {
            String value = sample.get();
            return value == null || value.isBlank() ? HardwarePresentation.html(HardwarePresentation.unavailable()) : value;
        } catch (RuntimeException | LinkageError ignored) {
            return HardwarePresentation.html(I18n.text("Could not read this category", "无法读取此类信息"));
        }
    }

    private static void initInfo() {
        // All data collection, including slow OSHI firmware/drive/network queries,
        // happens on the shared worker. Only immutable escaped strings reach Swing.
        String[] html = {
                safe(DetailForm::getOsInfo), safe(DetailForm::getComputerInfo), safe(DetailForm::getBaseBoardInfo),
                safe(DetailForm::getCpuInfo), safe(DetailForm::getMemoryInfo), safe(DetailForm::getStorageInfo),
                safe(DetailForm::getGraphicsCardsInfo), safe(DetailForm::getDisplayInfo), safe(DetailForm::getSoundCardsInfo),
                safe(DetailForm::getNetworkInfo), safe(() -> PowerSourceForm.getPowerInfoText(App.si.getHardware().getPowerSources()))
        };
        SamplingService.publish("detail", () -> {
            DetailForm detail = getInstance();
            JTextPane[] panes = detail.infoPanes();
            for (int i = 0; i < panes.length; i++) ScrollUtil.setTextAtTop(panes[i], html[i]);
            ScrollUtil.scrollToTop(detail.scrollPane);
        });
    }

    private static void f(StringBuilder builder, String en, String zh, Object value) {
        HardwarePresentation.field(builder, I18n.text(en, zh), value);
    }
    private static String bytes(long count) {
        return count > 0 ? DataSizeUtil.format(count) : HardwarePresentation.unavailable();
    }
    private static String count(long count) {
        return count > 0 ? Long.toString(count) : HardwarePresentation.unavailable();
    }

    private static String getOsInfo() {
        StringBuilder b = new StringBuilder();
        OperatingSystem os = App.si.getOperatingSystem();
        f(b, "Manufacturer", "厂商", os.getManufacturer());
        f(b, "Family", "系统类型", os.getFamily());
        f(b, "Version", "版本", os.getVersionInfo());
        f(b, "Bitness", "位数", count(os.getBitness()));
        f(b, "Max file descriptors", "最大文件描述符", count(os.getFileSystem().getMaxFileDescriptors()));
        f(b, "Open file descriptors", "已打开文件描述符", count(os.getFileSystem().getOpenFileDescriptors()));
        f(b, "Thread count", "线程数", count(os.getThreadCount()));
        f(b, "Process count", "进程数", count(os.getProcessCount()));
        long bootTime = os.getSystemBootTime();
        f(b, "System boot time", "系统启动时间", bootTime > 0 ? DateFormatUtils.format(bootTime * 1000, "yyyy-MM-dd HH:mm:ss") : HardwarePresentation.unavailable());
        long uptime = os.getSystemUptime();
        f(b, "Uptime", "运行时长", uptime >= 0 ? DateTimeUtil.toReadableTime(uptime) : HardwarePresentation.unavailable());
        return b.toString();
    }

    private static String getComputerInfo() {
        StringBuilder b = new StringBuilder();
        ComputerSystem computer = App.si.getHardware().getComputerSystem();
        f(b, "Manufacturer", "厂商", computer.getManufacturer());
        f(b, "Model", "型号", computer.getModel());
        f(b, "Serial number", "序列号", HardwarePresentation.hidden());
        f(b, "Hardware UUID", "硬件 UUID", HardwarePresentation.hidden());
        Firmware firmware = computer.getFirmware();
        f(b, "Firmware manufacturer", "固件厂商", firmware.getManufacturer());
        f(b, "Firmware name", "固件名称", firmware.getName());
        f(b, "Firmware description", "固件描述", firmware.getDescription());
        f(b, "Firmware version", "固件版本", firmware.getVersion());
        f(b, "Firmware release date", "固件发布日期", firmware.getReleaseDate());
        return b.toString();
    }

    private static String getBaseBoardInfo() {
        StringBuilder b = new StringBuilder();
        Baseboard board = App.si.getHardware().getComputerSystem().getBaseboard();
        f(b, "Manufacturer", "厂商", board.getManufacturer());
        f(b, "Model", "型号", board.getModel());
        f(b, "Version", "版本", board.getVersion());
        f(b, "Serial number", "序列号", HardwarePresentation.hidden());
        return b.toString();
    }

    private static String getCpuInfo() {
        StringBuilder b = new StringBuilder();
        CentralProcessor cpu = App.si.getHardware().getProcessor();
        CentralProcessor.ProcessorIdentifier id = cpu.getProcessorIdentifier();
        f(b, "Name", "名称", id.getName());
        f(b, "Vendor", "厂商", id.getVendor());
        f(b, "Microarchitecture", "微架构", id.getMicroarchitecture());
        f(b, "Family", "系列", id.getFamily());
        f(b, "Model", "型号", id.getModel());
        f(b, "Processor ID", "处理器标识", HardwarePresentation.hidden());
        f(b, "Physical packages", "物理封装数", count(cpu.getPhysicalPackageCount()));
        f(b, "Physical cores", "物理核心数", count(cpu.getPhysicalProcessorCount()));
        f(b, "Logical cores", "逻辑核心数", count(cpu.getLogicalProcessorCount()));
        f(b, "Max frequency", "最高频率", HardwarePresentation.positiveMeasure(cpu.getMaxFreq() / 1_000_000_000d, "GHz"));
        return b.toString();
    }

    private static String getMemoryInfo() {
        StringBuilder b = new StringBuilder();
        GlobalMemory memory = App.si.getHardware().getMemory();
        f(b, "Total", "总容量", bytes(memory.getTotal()));
        f(b, "Page size", "页大小", bytes(memory.getPageSize()));
        List<PhysicalMemory> modules = memory.getPhysicalMemory();
        if (modules.isEmpty()) f(b, "Module details", "内存条详情", HardwarePresentation.unavailable());
        int i = 0;
        for (PhysicalMemory module : modules) {
            b.append("<br/>");
            f(b, "Physical memory", "物理内存", "#" + ++i);
            f(b, "Manufacturer", "厂商", module.getManufacturer());
            f(b, "Type", "类型", module.getMemoryType());
            f(b, "Capacity", "容量", bytes(module.getCapacity()));
            f(b, "Clock speed", "时钟频率", HardwarePresentation.positiveMeasure(module.getClockSpeed() / 1_000_000d, "MHz"));
        }
        return b.toString();
    }

    private static String getStorageInfo() {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (HWDiskStore disk : App.si.getHardware().getDiskStores()) {
            if (!b.isEmpty()) b.append("<br/>");
            f(b, "Disk", "磁盘", "#" + ++i);
            f(b, "Model", "型号", disk.getModel());
            f(b, "Serial number", "序列号", HardwarePresentation.hidden());
            f(b, "Capacity", "容量", bytes(disk.getSize()));
            int partitionNumber = 0;
            for (HWPartition partition : disk.getPartitions()) {
                f(b, "Partition", "分区", "#" + ++partitionNumber);
                f(b, "Type", "类型", partition.getType());
                f(b, "Capacity", "容量", bytes(partition.getSize()));
                // Omit user volume names, mount paths and UUIDs.
            }
        }
        return b.toString();
    }

    private static String getGraphicsCardsInfo() {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (GraphicsCard card : App.si.getHardware().getGraphicsCards()) {
            if (!b.isEmpty()) b.append("<br/>");
            f(b, "Graphics card", "显卡", "#" + ++i);
            f(b, "Name", "名称", card.getName());
            f(b, "Vendor", "厂商", card.getVendor());
            f(b, "Version", "版本", card.getVersionInfo());
            f(b, "VRAM (reported)", "显存（系统报告）", bytes(card.getVRam()));
        }
        return b.toString();
    }

    private static String getDisplayInfo() {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (Display display : App.si.getHardware().getDisplays()) {
            if (!b.isEmpty()) b.append("<br/>");
            HardwarePresentation.DisplaySnapshot facts = HardwarePresentation.displaySnapshot(display);
            f(b, "Display", "显示器", "#" + ++i);
            f(b, "Model", "型号", facts.model());
            f(b, "Active pixel dimensions", "当前像素尺寸", facts.activePixels());
            f(b, "Logical dimensions", "逻辑尺寸", facts.logicalSize());
            f(b, "Refresh rate", "刷新率", facts.refreshRate());
            f(b, "Advertised timing (EDID, not active resolution)", "EDID 标称分辨率（非当前显示模式）", facts.advertisedTiming());
            f(b, "Physical size", "物理尺寸", facts.physicalSize());
            f(b, "EDID base block", "EDID 基础块", facts.edidStatus());
            f(b, "Serial number", "序列号", HardwarePresentation.hidden());
        }
        return b.toString();
    }

    private static String getSoundCardsInfo() {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (SoundCard card : App.si.getHardware().getSoundCards()) {
            if (!b.isEmpty()) b.append("<br/>");
            f(b, "Sound card", "声卡", "#" + ++i);
            f(b, "Name", "名称", card.getName());
            f(b, "Codec", "编解码器", card.getCodec());
            f(b, "Driver version", "驱动版本", card.getDriverVersion());
        }
        return b.toString();
    }

    private static String getNetworkInfo() {
        StringBuilder b = new StringBuilder();
        f(b, "Host name", "主机名", HardwarePresentation.hidden());
        f(b, "Domain name", "域名", HardwarePresentation.hidden());
        f(b, "Default gateways", "默认网关", HardwarePresentation.hidden());
        f(b, "DNS servers", "DNS 服务器", HardwarePresentation.hidden());
        int i = 0;
        for (NetworkIF adapter : App.si.getHardware().getNetworkIFs(true)) {
            b.append("<br/>");
            f(b, "Network interface", "网络接口", "#" + ++i);
            f(b, "Name", "名称", adapter.getName());
            f(b, "MTU", "最大传输单元", count(adapter.getMTU()));
            f(b, "Link speed", "链路速率", HardwarePresentation.positiveMeasure(adapter.getSpeed() / 1_000_000d, "Mbps"));
            f(b, "MAC address", "MAC 地址", HardwarePresentation.hidden());
            f(b, "IP addresses", "IP 地址", HardwarePresentation.hidden());
        }
        return b.toString();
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
        panel1.setLayout(new GridLayoutManager(12, 1, new Insets(0, 0, 0, 0), -1, -1));
        scrollPane.setViewportView(panel1);
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        osLabel = new JLabel();
        osLabel.setText("Operating System");
        panel2.add(osLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        osTextPane = new JTextPane();
        panel2.add(osTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel3, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        computerLabel = new JLabel();
        computerLabel.setText("Computer");
        panel3.add(computerLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        computerTextPane = new JTextPane();
        panel3.add(computerTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel4 = new JPanel();
        panel4.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel4, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        baseBoardLabel = new JLabel();
        baseBoardLabel.setText("Base Board");
        panel4.add(baseBoardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        baseBoardTextPane = new JTextPane();
        panel4.add(baseBoardTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel5 = new JPanel();
        panel5.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel5, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        cpuLabel = new JLabel();
        cpuLabel.setText("CPU");
        panel5.add(cpuLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        cpuTextPane = new JTextPane();
        panel5.add(cpuTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel6 = new JPanel();
        panel6.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel6, new GridConstraints(4, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        memoryLabel = new JLabel();
        memoryLabel.setText("Memory");
        panel6.add(memoryLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        memoryTextPane = new JTextPane();
        panel6.add(memoryTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel7 = new JPanel();
        panel7.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel7, new GridConstraints(5, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        storageLabel = new JLabel();
        storageLabel.setText("Storage");
        panel7.add(storageLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        storageTextPane = new JTextPane();
        panel7.add(storageTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel8 = new JPanel();
        panel8.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel8, new GridConstraints(6, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        graphicsCardLabel = new JLabel();
        graphicsCardLabel.setText("Graphics Card");
        panel8.add(graphicsCardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        graphicsCardTextPane = new JTextPane();
        panel8.add(graphicsCardTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel9 = new JPanel();
        panel9.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel9, new GridConstraints(7, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        displayLabel = new JLabel();
        displayLabel.setText("Display");
        panel9.add(displayLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        displayTextPane = new JTextPane();
        panel9.add(displayTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel10 = new JPanel();
        panel10.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel10, new GridConstraints(8, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        soundCardLabel = new JLabel();
        soundCardLabel.setText("Sound Card");
        panel10.add(soundCardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        soundCardTextPane = new JTextPane();
        panel10.add(soundCardTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel11 = new JPanel();
        panel11.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel11, new GridConstraints(9, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        networkLabel = new JLabel();
        networkLabel.setText("Network");
        panel11.add(networkLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        networkTextPane = new JTextPane();
        panel11.add(networkTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel12 = new JPanel();
        panel12.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel12, new GridConstraints(10, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        powerSourceLabel = new JLabel();
        powerSourceLabel.setText("Power Source");
        panel12.add(powerSourceLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        powerSourceTextPane = new JTextPane();
        panel12.add(powerSourceTextPane, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel1.add(spacer1, new GridConstraints(11, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_VERTICAL, 1, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
