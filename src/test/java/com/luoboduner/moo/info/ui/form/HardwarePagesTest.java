package com.luoboduner.moo.info.ui.form;

import com.luoboduner.moo.info.util.HardwarePresentation;
import org.junit.jupiter.api.Test;
import oshi.hardware.PowerSource;
import oshi.hardware.Display;
import oshi.hardware.DisplayInfo;
import oshi.hardware.DisplayMode;
import oshi.hardware.UsbDevice;

import javax.swing.*;
import java.awt.Component;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class HardwarePagesTest {
    private static byte[] edidFixture() {
        byte[] data = new byte[128];
        Arrays.fill(data, 1, 7, (byte) 255);
        data[18] = 1;
        data[19] = 4;
        data[21] = 60;
        data[22] = 34;
        data[54] = 1; // nonzero timing clock, 1920x1080 advertised active pixels
        data[56] = (byte) 0x80;
        data[57] = 0x18;
        data[58] = 0x71;
        data[59] = 0x38;
        data[60] = 0x2d;
        data[61] = 0x40;
        data[75] = (byte) 0xfc;
        System.arraycopy("Demo panel".getBytes(StandardCharsets.US_ASCII), 0, data, 77, "Demo panel".length());
        data[93] = (byte) 0xff;
        System.arraycopy("SECRET_SERIAL".getBytes(StandardCharsets.US_ASCII), 0, data, 95, "SECRET_SERIAL".length());
        checksum(data);
        return data;
    }

    private static void checksum(byte[] data) {
        int sum = 0;
        for (int i = 0; i < 127; i++) sum += Byte.toUnsignedInt(data[i]);
        data[127] = (byte) -sum;
    }

    @Test void displayFactsUseValidEdidAndNeverShowSerialOrZeroTiming() {
        byte[] data = edidFixture();
        var facts = HardwarePresentation.displayFacts(data);
        assertTrue(facts.validEdid());
        assertEquals("Demo panel", facts.model());
        assertEquals("1920 × 1080", facts.advertisedTiming());
        assertEquals("60 × 34 cm", facts.physicalSize());
        assertFalse(facts.summary().contains("SECRET_SERIAL"));
        data[56] = 0;
        data[58] = 0;
        checksum(data);
        assertEquals("", HardwarePresentation.displayFacts(data).advertisedTiming());
        data[0] = 1;
        assertFalse(HardwarePresentation.displayFacts(data).validEdid());
        assertEquals("", HardwarePresentation.displayFacts(new byte[5]).advertisedTiming());
        assertEquals("", HardwarePresentation.displayFacts(null).physicalSize());
        DisplayInfo synthetic = (DisplayInfo) Proxy.newProxyInstance(
                HardwarePagesTest.class.getClassLoader(), new Class<?>[]{DisplayInfo.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isEdidSynthetic" -> true;
                    case "getModel" -> "Synthetic panel";
                    case "getSerialNo", "getProductSerialNumber" -> throw new AssertionError("Do not collect display serial");
                    default -> throw new AssertionError(method.getName());
                });
        DisplayMode active = (DisplayMode) Proxy.newProxyInstance(
                HardwarePagesTest.class.getClassLoader(), new Class<?>[]{DisplayMode.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getWidth" -> 1440;
                    case "getHeight" -> 900;
                    case "getPixelWidth" -> 2880;
                    case "getPixelHeight" -> 1800;
                    case "getRefreshRate" -> 60d;
                    default -> throw new AssertionError(method.getName());
                });
        Display display = (Display) Proxy.newProxyInstance(
                HardwarePagesTest.class.getClassLoader(), new Class<?>[]{Display.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getEdid" -> edidFixture();
                    case "getDisplayInfo" -> synthetic;
                    case "getCurrentMode" -> Optional.of(active);
                    default -> throw new AssertionError(method.getName());
                });
        var snapshot = HardwarePresentation.displaySnapshot(display);
        assertEquals("Synthetic panel", snapshot.model());
        assertEquals("2880 × 1800", snapshot.activePixels());
        assertEquals("1440 × 900", snapshot.logicalSize());
        assertEquals("60.00 Hz", snapshot.refreshRate());
        assertEquals("", snapshot.advertisedTiming());
        assertEquals("", snapshot.physicalSize());
    }

    @Test void unavailableBatteryMeasuresNeverBecomeBogusZeroOrInfiniteValues() {
        String unknown = HardwarePresentation.unavailable();
        assertEquals(unknown, HardwarePresentation.percent(Double.NaN));
        assertEquals(unknown, HardwarePresentation.percent(-1));
        assertEquals(unknown, HardwarePresentation.percent(1.1));
        assertEquals("0.0%", HardwarePresentation.percent(0));
        assertEquals(unknown, HardwarePresentation.temperature(0));
        assertEquals(unknown, HardwarePresentation.remaining(-2));
        assertEquals(unknown, HardwarePresentation.remaining(Double.POSITIVE_INFINITY));
        assertEquals(unknown, HardwarePresentation.batteryHealth(0, 1, PowerSource.CapacityUnits.MAH));
        assertEquals(unknown, HardwarePresentation.batteryHealth(80, 100, PowerSource.CapacityUnits.RELATIVE));
        assertEquals("80.0%", HardwarePresentation.batteryHealth(80, 100, PowerSource.CapacityUnits.MAH));
        assertEquals("0 mWh", HardwarePresentation.capacity(0, PowerSource.CapacityUnits.MWH, true));
        assertEquals(unknown, HardwarePresentation.capacity(0, PowerSource.CapacityUnits.MWH, false));
        assertTrue(HardwarePresentation.html("<img src=x> & test").startsWith("&lt;img"));
    }

    private static PowerSource battery(double percent) {
        return (PowerSource) Proxy.newProxyInstance(HardwarePagesTest.class.getClassLoader(), new Class<?>[]{PowerSource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> "Example battery";
                    case "getDeviceName" -> "<literal>";
                    case "getManufacturer" -> "Example";
                    case "getChemistry" -> "Li-ion";
                    case "getCapacityUnits" -> PowerSource.CapacityUnits.MAH;
                    case "getCurrentCapacity" -> (int) (5000 * percent);
                    case "getMaxCapacity" -> 5000;
                    case "getDesignCapacity" -> 5500;
                    case "getCycleCount" -> 200;
                    case "getRemainingCapacityPercent" -> percent;
                    case "getTimeRemainingEstimated" -> 3600d;
                    case "getTemperature" -> 32d;
                    case "getPowerUsageRate" -> -1d;
                    case "getVoltage" -> 12d;
                    case "getManufactureDate" -> null;
                    case "isCharging", "isPowerOnLine" -> false;
                    case "isDischarging" -> true;
                    case "getSerialNumber" -> throw new AssertionError("Should not collect serial");
                    default -> throw new AssertionError(method.getName());
                });
    }

    @Test void desktopEmptyAndHotplugPowerCardsReuseComponents() throws Exception {
        String desktop = PowerSourceForm.getPowerInfoText(List.of());
        assertFalse(desktop.contains("0.0%"));
        String power = PowerSourceForm.getPowerInfoText(List.of(battery(.4)));
        assertTrue(power.contains("&lt;literal&gt;"));
        assertFalse(power.contains("<literal>"));
        SwingUtilities.invokeAndWait(() -> {
            PowerSourceForm form = new PowerSourceForm();
            form.applyPowerInfo(List.of());
            assertEquals(1, form.getPowerBasePanel().getComponentCount());
            var first = PowerSourceForm.BatteryInfo.from(battery(.4));
            form.applyPowerInfo(List.of(first));
            Component card = form.getPowerBasePanel().getComponent(0);
            var next = PowerSourceForm.BatteryInfo.from(battery(.6));
            form.applyPowerInfo(List.of(next));
            assertSame(card, form.getPowerBasePanel().getComponent(0));
            form.applyPowerInfo(List.of());
            assertEquals(1, form.getPowerBasePanel().getComponentCount());
            assertNotSame(card, form.getPowerBasePanel().getComponent(0));
            assertFalse(form.getPowerInfoTextPane().isEditable());
        });
    }

    @Test void usbTreeMatchesDescendantAndDoesNotCollectSensitiveIds() throws Exception {
        UsbDevice child = usb("Demo Peripheral", List.of());
        UsbForm.UsbInfo info = UsbForm.UsbInfo.from(usb("Parent hub", List.of(child)), 0, new AtomicInteger(10));
        assertEquals(2, info.count());
        var filtered = UsbForm.filtered(List.of(info), "peripheral");
        assertEquals(1, filtered.size());
        assertEquals("Parent hub", filtered.getFirst().name());
        assertEquals("Demo Peripheral", filtered.getFirst().children().getFirst().name());
        assertTrue(UsbForm.filtered(List.of(info), "no match").isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            UsbForm form = new UsbForm();
            form.applyDevices(List.of(info));
            assertTrue(form.getDeviceTree().getRowCount() >= 2);
            form.getSearchField().setText("peripheral");
            assertTrue(form.getDeviceTree().getRowCount() >= 2);
            form.getDeviceTree().setSelectionRow(1);
            assertTrue(form.getInfoPane().getText().contains("Demo Peripheral"));
            form.applyDevices(List.of(info));
            assertNotNull(form.getDeviceTree().getSelectionPath());
            form.applyDevices(List.of());
            assertEquals(0, form.getDeviceTree().getRowCount());
        });
    }

    private static UsbDevice usb(String name, List<UsbDevice> children) {
        return (UsbDevice) Proxy.newProxyInstance(HardwarePagesTest.class.getClassLoader(), new Class<?>[]{UsbDevice.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getVendor" -> "Vendor";
                    case "getVendorId" -> "1234";
                    case "getProductId" -> "5678";
                    case "getConnectedDevices" -> children;
                    case "getSerialNumber", "getUniqueDeviceId" -> throw new AssertionError("Do not collect sensitive USB IDs");
                    default -> throw new AssertionError(method.getName());
                });
    }
}
