package com.luoboduner.moo.info.util;

import oshi.hardware.PowerSource;
import oshi.hardware.Display;
import oshi.hardware.DisplayInfo;
import oshi.hardware.DisplayMode;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Read-only, privacy-preserving presentation of optional hardware fields. */
public final class HardwarePresentation {
    private HardwarePresentation() { }

    public static String unavailable() { return I18n.text("Not available", "不可用"); }
    public static String hidden() { return I18n.text("Hidden", "已隐藏"); }

    public static boolean present(Object value) {
        if (value == null) return false;
        String text = value.toString().strip();
        return !text.isEmpty() && !text.equalsIgnoreCase("unknown") && !text.equalsIgnoreCase("none")
                && !text.equalsIgnoreCase("n/a") && !text.equalsIgnoreCase("not available")
                && !text.equalsIgnoreCase("null") && !text.equalsIgnoreCase("not specified");
    }

    public static String text(Object value) {
        return present(value) ? value.toString().replaceAll("[\\p{Cntrl}]", " ").strip() : unavailable();
    }

    public static String identifier(Object value) {
        return present(value) ? hidden() : unavailable();
    }

    public static String html(Object value) {
        return text(value).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    public static void field(StringBuilder result, String label, Object value) {
        if (!result.isEmpty()) result.append("<br/>");
        result.append("<b>").append(html(label)).append(": </b>").append(html(value));
    }

    public static String percent(double ratio) {
        return Double.isFinite(ratio) && ratio >= 0 && ratio <= 1
                ? String.format(Locale.ROOT, "%.1f%%", ratio * 100) : unavailable();
    }

    public static String capacity(int amount, PowerSource.CapacityUnits units, boolean zeroIsValid) {
        if (amount < 0 || amount == 0 && !zeroIsValid || units == null) return unavailable();
        String unit = switch (units) {
            case MWH -> "mWh";
            case MAH -> "mAh";
            case RELATIVE -> I18n.text("relative units", "相对单位");
        };
        return amount + " " + unit;
    }

    public static String batteryHealth(int max, int design, PowerSource.CapacityUnits units) {
        if (max <= 0 || design <= 0 || units == null || units == PowerSource.CapacityUnits.RELATIVE)
            return unavailable();
        return String.format(Locale.ROOT, "%.1f%%", max * 100d / design);
    }

    public static String temperature(double celsius) {
        // OSHI uses zero for unavailable temperatures on several platforms.
        return Double.isFinite(celsius) && celsius != 0 && celsius >= -50 && celsius <= 100
                ? String.format(Locale.ROOT, "%.1f °C", celsius) : unavailable();
    }

    public static String remaining(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0 || seconds > 30d * 24 * 3600)
            return unavailable();
        long minutes = Math.round(seconds / 60d);
        return String.format(Locale.ROOT, "%d:%02d", minutes / 60, minutes % 60);
    }

    public static String positiveMeasure(double value, String suffix) {
        return Double.isFinite(value) && value > 0
                ? String.format(Locale.ROOT, "%.2f %s", value, suffix) : unavailable();
    }

    /** EDID advertised timing is not the selected/active OS display mode. */
    public record DisplayFacts(String model, String advertisedTiming, String physicalSize, boolean validEdid) {
        public String summary() {
            return model + (advertisedTiming.isEmpty() ? "" : " · " + advertisedTiming + " (EDID)")
                    + (physicalSize.isEmpty() ? "" : " · " + physicalSize);
        }
    }

    /** Accept complete, checksummed EDID base blocks only. Never display serial descriptors. */
    public static DisplayFacts displayFacts(byte[] edid) {
        String unknownDisplay = I18n.text("Unknown display", "未知显示器");
        if (edid == null || edid.length < 128 || u(edid[0]) != 0 || u(edid[7]) != 0)
            return new DisplayFacts(unknownDisplay, "", "", false);
        for (int i = 1; i <= 6; i++) {
            if (u(edid[i]) != 255) return new DisplayFacts(unknownDisplay, "", "", false);
        }
        int sum = 0;
        for (int i = 0; i < 128; i++) sum += u(edid[i]);
        if ((sum & 255) != 0 || u(edid[18]) != 1)
            return new DisplayFacts(unknownDisplay, "", "", false);

        String name = unknownDisplay;
        String timing = "";
        for (int i = 54; i + 18 <= 126; i += 18) {
            int clock = u(edid[i]) | u(edid[i + 1]) << 8;
            if (clock == 0) {
                if (u(edid[i + 2]) == 0 && u(edid[i + 3]) == 252 && u(edid[i + 4]) == 0) {
                    String descriptor = new String(edid, i + 5, 13, StandardCharsets.US_ASCII)
                            .split("[\\r\\n\\u0000]", 2)[0].strip();
                    if (present(descriptor) && descriptor.chars().allMatch(c -> c >= 32 && c <= 126)) name = descriptor;
                }
                continue;
            }
            if (!timing.isEmpty()) continue;
            int horizontal = u(edid[i + 2]) | (u(edid[i + 4]) & 0xF0) << 4;
            int horizontalBlank = u(edid[i + 3]) | (u(edid[i + 4]) & 0x0F) << 8;
            int vertical = u(edid[i + 5]) | (u(edid[i + 7]) & 0xF0) << 4;
            int verticalBlank = u(edid[i + 6]) | (u(edid[i + 7]) & 0x0F) << 8;
            if (horizontal > 0 && vertical > 0 && horizontalBlank > 0 && verticalBlank > 0) {
                timing = horizontal + " × " + vertical;
                if ((u(edid[i + 17]) & 0x80) != 0) timing += " (interlaced)";
            }
        }
        int widthCm = u(edid[21]), heightCm = u(edid[22]);
        String size = widthCm > 0 && heightCm > 0
                ? widthCm + " × " + heightCm + " cm" : "";
        return new DisplayFacts(name, timing, size, true);
    }

    public record DisplaySnapshot(String model, String activePixels, String logicalSize, String refreshRate,
                                  String advertisedTiming, String physicalSize, String edidStatus) {
        public String summary() {
            String mode = !activePixels.isEmpty() ? activePixels + " (" + I18n.text("active", "当前") + ")"
                    : !logicalSize.isEmpty() ? logicalSize + " (" + I18n.text("logical", "逻辑") + ")"
                    : !advertisedTiming.isEmpty() ? advertisedTiming + " (EDID)" : "";
            return model + (mode.isEmpty() ? "" : " · " + mode) + (physicalSize.isEmpty() ? "" : " · " + physicalSize);
        }
    }

    public static DisplaySnapshot displaySnapshot(Display display) {
        DisplayFacts edid = displayFacts(display.getEdid());
        String model = edid.model();
        boolean synthetic = false;
        try {
            DisplayInfo info = display.getDisplayInfo();
            if (info != null) {
                synthetic = info.isEdidSynthetic();
                if (present(info.getModel())) model = text(info.getModel());
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Preserve a validated base block when native model details are unavailable.
        }
        String activePixels = "", logicalSize = "", refreshRate = "";
        try {
            DisplayMode mode = display.getCurrentMode().orElse(null);
            if (mode != null) {
                activePixels = dimensions(mode.getPixelWidth(), mode.getPixelHeight());
                logicalSize = dimensions(mode.getWidth(), mode.getHeight());
                double refresh = mode.getRefreshRate();
                if (Double.isFinite(refresh) && refresh > 0) refreshRate = String.format(Locale.ROOT, "%.2f Hz", refresh);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // EDID timings remain clearly labelled advertised, not active.
        }
        String status = synthetic ? I18n.text("Synthetic; no EDID measurements assumed", "合成数据，不推测 EDID 测量值")
                : edid.validEdid() ? I18n.text("Validated", "已验证") : unavailable();
        return new DisplaySnapshot(model, activePixels, logicalSize, refreshRate,
                synthetic ? "" : edid.advertisedTiming(), synthetic ? "" : edid.physicalSize(), status);
    }
    private static String dimensions(int width, int height) {
        return width > 0 && height > 0 ? width + " × " + height : "";
    }

    private static int u(byte value) { return Byte.toUnsignedInt(value); }
}
