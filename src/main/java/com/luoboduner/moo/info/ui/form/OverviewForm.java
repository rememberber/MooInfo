package com.luoboduner.moo.info.ui.form;

import cn.hutool.core.io.unit.DataSizeUtil;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import com.luoboduner.moo.info.App;
import com.luoboduner.moo.info.ui.Style;
import com.luoboduner.moo.info.util.ScrollUtil;
import com.luoboduner.moo.info.util.EdtUtil;
import com.luoboduner.moo.info.util.HardwarePresentation;
import com.luoboduner.moo.info.util.I18n;
import com.luoboduner.moo.info.util.SamplingService;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;
import oshi.hardware.*;
import oshi.software.os.OperatingSystem;
import oshi.util.FormatUtil;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * OverviewForm
 *
 * @author <a href="https://github.com/rememberber">RememBerBer</a>
 * @since 2021/11/12.
 */
@Getter
public class OverviewForm {
    private static volatile boolean overviewReady;
    private boolean uiInitialized;

    public static boolean isOverviewReady() { return overviewReady; }

    private static OverviewForm overviewForm;
    private JPanel mainPanel;
    private JLabel deviceNameLabel;
    private JLabel osNameLabel;
    private JLabel cpuLabel;
    private JLabel cpuInfo;
    private JLabel memoryLabel;
    private JLabel memoryInfo;
    private JLabel graphicsCardLabel;
    private JLabel graphicsCardInfo;
    private JLabel baseBoardLabel;
    private JLabel baseBoardInfoLabel;
    private JLabel diskStorageLabel;
    private JLabel diskStorageInfoLabel;
    private JLabel displayInfoLabel;
    private JLabel displayLabel;
    private JLabel soundCardLabel;
    private JLabel soundCardInfoLabel;
    private JLabel powerSourceLabel;
    private JLabel powerSourceInfoLabel;
    private JLabel firmwareInfoLabel;
    private JLabel firmwareLabel;
    private JScrollPane scrollPane;

    public static synchronized OverviewForm getInstance() {
        if (overviewForm == null) {
            overviewForm = new OverviewForm();
        }
        return overviewForm;
    }

    public static void init() {
        EdtUtil.runAndWait(OverviewForm::initUi);
        SamplingService.register("overview", 0, OverviewForm::initInfo);
    }

    private static void initUi() {
        OverviewForm overviewForm = getInstance();
        if (overviewForm.uiInitialized) return;
        overviewForm.uiInitialized = true;
        for (JLabel label : overviewForm.infoLabels()) {
            label.putClientProperty("html.disable", true);
            label.setText(I18n.text("Reading…", "读取中…"));
        }

        Style.emphaticIndicatorFont(overviewForm.getDeviceNameLabel());
        Style.emphaticIndicatorFont(overviewForm.getOsNameLabel());

        Style.emphaticLabelFont(overviewForm.getCpuLabel());
        Style.emphaticLabelFont(overviewForm.getMemoryLabel());
        Style.emphaticLabelFont(overviewForm.getGraphicsCardLabel());
        Style.emphaticLabelFont(overviewForm.getBaseBoardLabel());
        Style.emphaticLabelFont(overviewForm.getDiskStorageLabel());
        Style.emphaticLabelFont(overviewForm.getDisplayLabel());
        Style.emphaticLabelFont(overviewForm.getSoundCardLabel());
        Style.emphaticLabelFont(overviewForm.getPowerSourceLabel());
        Style.emphaticLabelFont(overviewForm.getFirmwareLabel());

        overviewForm.getCpuLabel().setIcon(SidebarIconPalette.pageIcon("icons/cpu.svg", 20));
        overviewForm.getMemoryLabel().setIcon(SidebarIconPalette.pageIcon("icons/memory.svg", 20));
        overviewForm.getGraphicsCardLabel().setIcon(SidebarIconPalette.pageIcon("icons/graphicsCard.svg", 20));
        overviewForm.getBaseBoardLabel().setIcon(SidebarIconPalette.pageIcon("icons/chip.svg", 20));
        overviewForm.getDiskStorageLabel().setIcon(SidebarIconPalette.pageIcon("icons/storage.svg", 20));
        overviewForm.getDisplayLabel().setIcon(SidebarIconPalette.pageIcon("icons/display.svg", 20));
        overviewForm.getSoundCardLabel().setIcon(SidebarIconPalette.pageIcon("icons/sound.svg", 20));
        overviewForm.getPowerSourceLabel().setIcon(SidebarIconPalette.pageIcon("icons/battery.svg", 20));
        overviewForm.getFirmwareLabel().setIcon(SidebarIconPalette.pageIcon("icons/firmware.svg", 20));

        ScrollUtil.smoothPane(overviewForm.getScrollPane());
    }

    private JLabel[] infoLabels() {
        return new JLabel[] {deviceNameLabel, osNameLabel, cpuInfo, memoryInfo, graphicsCardInfo,
                baseBoardInfoLabel, diskStorageInfoLabel, displayInfoLabel, soundCardInfoLabel,
                powerSourceInfoLabel, firmwareInfoLabel};
    }

    private static void initInfo() {
        try {
            HardwareAbstractionLayer hardware = App.si.getHardware();
            ComputerSystem computerSystem = hardware.getComputerSystem();
            String device = HardwarePresentation.text(computerSystem.getManufacturer());
            if (HardwarePresentation.present(computerSystem.getModel())) device += " " + HardwarePresentation.text(computerSystem.getModel());
            OperatingSystem operatingSystem = App.si.getOperatingSystem();
            String[] values = {
                    device, HardwarePresentation.text(operatingSystem),
                    safe(() -> hardware.getProcessor().getProcessorIdentifier().getName()),
                    safe(() -> getMemoryInfo(hardware.getMemory())),
                    safe(() -> getGraphicsCardInfo(hardware)),
                    safe(() -> getBaseBoardInfo(computerSystem.getBaseboard())),
                    safe(() -> getDiskStorageInfo(hardware)),
                    safe(() -> getDisplayInfo(hardware)),
                    safe(() -> getSoundCardInfo(hardware)),
                    safe(() -> getPowerSourceInfo(hardware)),
                    safe(() -> getFirmware(hardware))
            };
            SamplingService.publish("overview", () -> {
                JLabel[] labels = getInstance().infoLabels();
                for (int i = 0; i < labels.length; i++) {
                    labels[i].setText(values[i]);
                    // Do not let driver-provided names trigger Swing HTML.
                    labels[i].setToolTipText(HardwarePresentation.html(values[i]));
                }
                overviewReady = true;
            });
        } catch (RuntimeException | LinkageError e) {
            SamplingService.publish("overview", () -> {
                for (JLabel label : getInstance().infoLabels())
                    if (!overviewReady) label.setText(I18n.text("Unable to read system information", "无法读取系统信息"));
            });
            throw e;
        }
    }

    private static String safe(Supplier<String> load) {
        try { return HardwarePresentation.text(load.get()); }
        catch (RuntimeException | LinkageError ignored) { return HardwarePresentation.unavailable(); }
    }

    /**
     * memory info text,like:"16 GB (SamSung DDR4 3200MHZ 8GB + SamSung DDR4 3200MHZ 8GB)"
     *
     * @param memory
     * @return
     */
    private static String getMemoryInfo(GlobalMemory memory) {
        long total = memory.getTotal();
        List<String> detailList = new ArrayList<>();
        for (PhysicalMemory physicalMemory : memory.getPhysicalMemory()) {
            StringBuilder detailBuilder = new StringBuilder();
            detailBuilder.append(HardwarePresentation.text(physicalMemory.getManufacturer()));
            if (HardwarePresentation.present(physicalMemory.getMemoryType()))
                detailBuilder.append(" ").append(HardwarePresentation.text(physicalMemory.getMemoryType()));
            if (physicalMemory.getClockSpeed() > 0)
                detailBuilder.append(" ").append(new BigDecimal(physicalMemory.getClockSpeed()).divide(new BigDecimal(1000000), 0, RoundingMode.HALF_UP)).append("MHz");
            if (physicalMemory.getCapacity() > 0) detailBuilder.append(" ").append(DataSizeUtil.format(physicalMemory.getCapacity()));
            detailList.add(detailBuilder.toString());
        }
        String summary = total > 0 ? DataSizeUtil.format(total) : HardwarePresentation.unavailable();
        return detailList.isEmpty() ? summary : summary + " (" + StringUtils.join(detailList, " + ") + ")";
    }

    /**
     * GraphicsCard info text,like:"NVIDIA GeForce MX450 8 GB + Intel(R) Iris(R) Xe Graphics 8 GB"
     *
     * @param hardware
     * @return
     */
    private static String getGraphicsCardInfo(HardwareAbstractionLayer hardware) {
        List<String> detailList = new ArrayList<>();
        StringBuilder detailBuilder;
        List<GraphicsCard> graphicsCards = hardware.getGraphicsCards();
        for (GraphicsCard graphicsCard : graphicsCards) {
            detailBuilder = new StringBuilder();
            detailBuilder.append(HardwarePresentation.text(graphicsCard.getName()));
            if (graphicsCard.getVRam() > 0) detailBuilder.append(" ").append(DataSizeUtil.format(graphicsCard.getVRam()));

            detailList.add(detailBuilder.toString());
        }
        return StringUtils.join(detailList, " + ");
    }

    /**
     * @return
     */
    private static String getBaseBoardInfo(Baseboard baseboard) {
        StringBuilder detailBuilder = new StringBuilder();
        detailBuilder.append(baseboard.getManufacturer());
        if (!"unknown".equals(baseboard.getModel())) {
            detailBuilder.append(" ").append(baseboard.getModel());
        }
        if (!"unknown".equals(baseboard.getVersion())) {
            detailBuilder.append(" ").append(baseboard.getVersion());
        }
        return detailBuilder.toString();
    }

    /**
     * Disk Storage info text,like:"KBG40ZNV512G KIOXIA (标准磁盘驱动器) 512 GB"
     *
     * @param hardware
     * @return
     */
    private static String getDiskStorageInfo(HardwareAbstractionLayer hardware) {
        List<String> detailList = new ArrayList<>();
        StringBuilder detailBuilder;
        List<HWDiskStore> diskStores = hardware.getDiskStores();
        for (HWDiskStore hwDiskStore : diskStores) {
            detailBuilder = new StringBuilder();
            detailBuilder.append(hwDiskStore.getModel());
            detailBuilder.append(" ").append(hwDiskStore.getSize() > 0 ? FormatUtil.formatBytesDecimal(hwDiskStore.getSize()) : "?");

            detailList.add(detailBuilder.toString());
        }
        return StringUtils.join(detailList, " + ");
    }

    /**
     * Display Info
     *
     * @param hardware
     * @return
     */
    private static String getDisplayInfo(HardwareAbstractionLayer hardware) {
        return StringUtils.join(hardware.getDisplays().stream()
                .map(display -> HardwarePresentation.displaySnapshot(display).summary()).toList(), " + ");
    }

    /**
     * @param hardware
     * @return
     */
    private static String getSoundCardInfo(HardwareAbstractionLayer hardware) {
        List<String> detailList = new ArrayList<>();
        StringBuilder detailBuilder;
        List<SoundCard> soundCards = hardware.getSoundCards();
        for (SoundCard soundCard : soundCards) {
            detailBuilder = new StringBuilder();
            detailBuilder.append(soundCard.getName());

            detailList.add(detailBuilder.toString());
        }

        return StringUtils.join(detailList, " + ");
    }

    /**
     * PowerSourceInfo
     *
     * @param hardware
     * @return
     */
    private static String getPowerSourceInfo(HardwareAbstractionLayer hardware) {
        List<PowerSource> sources = hardware.getPowerSources();
        if (sources.isEmpty()) return I18n.text("No battery detected", "未检测到电池");
        List<String> descriptions = new ArrayList<>();
        for (PowerSource source : sources) {
            String description = HardwarePresentation.text(source.getName());
            if (HardwarePresentation.present(source.getManufacturer()))
                description += " " + HardwarePresentation.text(source.getManufacturer());
            String max = HardwarePresentation.capacity(source.getMaxCapacity(), source.getCapacityUnits(), false);
            if (!max.equals(HardwarePresentation.unavailable())) description += " " + max;
            descriptions.add(description);
        }
        return String.join(" + ", descriptions);
    }

    /**
     * Firmware
     *
     * @param hardware
     * @return
     */
    private static String getFirmware(HardwareAbstractionLayer hardware) {
        Firmware firmware = hardware.getComputerSystem().getFirmware();

        StringBuilder detailBuilder = new StringBuilder();
        detailBuilder.append(firmware.getManufacturer());
        detailBuilder.append(" ").append(firmware.getName());
        detailBuilder.append(" ").append(firmware.getDescription());
        detailBuilder.append(" ").append(firmware.getVersion());
        detailBuilder.append(" ").append(firmware.getReleaseDate());

        return detailBuilder.toString();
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
        panel1.setLayout(new GridLayoutManager(4, 1, new Insets(0, 0, 0, 0), -1, -1));
        scrollPane.setViewportView(panel1);
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(2, 1, new Insets(10, 10, 10, 10), -1, -1));
        panel1.add(panel2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new GridLayoutManager(1, 2, new Insets(10, 10, 10, 10), -1, -1));
        panel2.add(panel3, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        deviceNameLabel = new JLabel();
        deviceNameLabel.setText("Device Name");
        panel3.add(deviceNameLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel3.add(spacer1, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JPanel panel4 = new JPanel();
        panel4.setLayout(new GridLayoutManager(1, 2, new Insets(10, 10, 10, 10), -1, -1));
        panel2.add(panel4, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        osNameLabel = new JLabel();
        osNameLabel.setText("OS Name");
        panel4.add(osNameLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer2 = new Spacer();
        panel4.add(spacer2, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final Spacer spacer3 = new Spacer();
        panel1.add(spacer3, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_VERTICAL, 1, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel5 = new JPanel();
        panel5.setLayout(new GridLayoutManager(9, 3, new Insets(10, 20, 10, 10), -1, -1));
        panel1.add(panel5, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        cpuInfo = new JLabel();
        cpuInfo.setText("CPU info");
        panel5.add(cpuInfo, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        memoryInfo = new JLabel();
        memoryInfo.setText("Memory info");
        panel5.add(memoryInfo, new GridConstraints(1, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        graphicsCardInfo = new JLabel();
        graphicsCardInfo.setText("GraphicsCard info");
        panel5.add(graphicsCardInfo, new GridConstraints(2, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        baseBoardInfoLabel = new JLabel();
        baseBoardInfoLabel.setText("BaseBoard info");
        panel5.add(baseBoardInfoLabel, new GridConstraints(3, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        diskStorageInfoLabel = new JLabel();
        diskStorageInfoLabel.setText("DiskStorage info");
        panel5.add(diskStorageInfoLabel, new GridConstraints(4, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        displayInfoLabel = new JLabel();
        displayInfoLabel.setText("Display info");
        panel5.add(displayInfoLabel, new GridConstraints(5, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        soundCardInfoLabel = new JLabel();
        soundCardInfoLabel.setText("SoundCard info");
        panel5.add(soundCardInfoLabel, new GridConstraints(6, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        powerSourceInfoLabel = new JLabel();
        powerSourceInfoLabel.setText("PowerSource info");
        panel5.add(powerSourceInfoLabel, new GridConstraints(7, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        firmwareInfoLabel = new JLabel();
        firmwareInfoLabel.setText("Firmware info");
        panel5.add(firmwareInfoLabel, new GridConstraints(8, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final Spacer spacer4 = new Spacer();
        panel5.add(spacer4, new GridConstraints(0, 2, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL, GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        final JPanel panel6 = new JPanel();
        panel6.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel6, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        cpuLabel = new JLabel();
        cpuLabel.setText("CPU");
        panel6.add(cpuLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel7 = new JPanel();
        panel7.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel7, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        memoryLabel = new JLabel();
        memoryLabel.setText("Memory");
        panel7.add(memoryLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel8 = new JPanel();
        panel8.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel8, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        graphicsCardLabel = new JLabel();
        graphicsCardLabel.setText("GraphicsCard");
        panel8.add(graphicsCardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel9 = new JPanel();
        panel9.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel9, new GridConstraints(3, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        baseBoardLabel = new JLabel();
        baseBoardLabel.setText("BaseBoard");
        panel9.add(baseBoardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel10 = new JPanel();
        panel10.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel10, new GridConstraints(4, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        diskStorageLabel = new JLabel();
        diskStorageLabel.setText("DiskStorage");
        panel10.add(diskStorageLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel11 = new JPanel();
        panel11.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel11, new GridConstraints(5, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        displayLabel = new JLabel();
        displayLabel.setText("Display");
        panel11.add(displayLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel12 = new JPanel();
        panel12.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel12, new GridConstraints(6, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        soundCardLabel = new JLabel();
        soundCardLabel.setText("SoundCard");
        panel12.add(soundCardLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel13 = new JPanel();
        panel13.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel13, new GridConstraints(7, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        powerSourceLabel = new JLabel();
        powerSourceLabel.setText("PowerSource");
        panel13.add(powerSourceLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel14 = new JPanel();
        panel14.setLayout(new GridLayoutManager(1, 1, new Insets(5, 0, 5, 0), -1, -1));
        panel5.add(panel14, new GridConstraints(8, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        firmwareLabel = new JLabel();
        firmwareLabel.setText("Firmware");
        panel14.add(firmwareLabel, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel15 = new JPanel();
        panel15.setLayout(new GridLayoutManager(1, 1, new Insets(0, 10, 0, 10), -1, -1));
        panel1.add(panel15, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JSeparator separator1 = new JSeparator();
        panel15.add(separator1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return mainPanel;
    }

}
