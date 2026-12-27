package com.luoboduner.moo.info.util;

import com.luoboduner.moo.info.ui.UiConsts;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;

import java.io.File;
import java.io.IOException;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * A deliberately narrow, read-only diagnostic snapshot. The export schema is an
 * allowlist, not a redacted dump of OSHI objects or environment variables.
 */
public final class DiagnosticReport {
    private static final String UNKNOWN = "Unknown";
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}(?:\\.[0-9]{1,6}){0,5}");
    private static final Pattern PRIVATE_MODEL = Pattern.compile(
            "(?i)(?:\\b(?:serial|uuid|hostname|user|username|token|address|password|macaddr)\\b|"
                    + "\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b|\\b[0-9a-f]{12,}\\b)");
    private static final Pattern CPU_MODEL = Pattern.compile(
            "(?i)^(?:Apple [MA][0-9]{1,2}(?: Pro| Max| Ultra|X|Z)?"
                    + "|Intel Core(?: Ultra)? (?:i[3579][- ]?[0-9][A-Z0-9]{1,10}|[3579] [0-9]{2,4}[A-Z]{0,5}|2 (?:Duo|Quad) [A-Z]?[0-9]{3,5})"
                    + "|Intel (?:Xeon(?: Platinum| Gold| Silver| Bronze| W)?|Pentium(?: Gold| Silver)?|Celeron|Atom|Processor) [A-Z]?[0-9][A-Z0-9-]{1,15}(?: v[1-9])?"
                    + "|AMD (?:Ryzen(?: Threadripper(?: PRO)?| [3579])|EPYC|Athlon) [0-9][A-Z0-9-]{1,15}(?: [0-9]+-Core)?"
                    + "|ARM (?:Cortex-[AXR][0-9]+|Neoverse [A-Z][0-9]+))"
                    + "(?: CPU| Processor| with Radeon Graphics| w/ Radeon Graphics)?$");

    private DiagnosticReport() { }

    public enum Format {
        MARKDOWN("Markdown", ".md"), JSON("JSON", ".json"), CSV("CSV", ".csv");

        private final String label;
        private final String extension;

        Format(String label, String extension) {
            this.label = label;
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }

        @Override
        public String toString() {
            return label + " (" + extension + ")";
        }
    }

    /**
     * Values are normalized at construction, including fixtures and callers
     * other than the hardware collector. A null means unavailable/unknown,
     * not zero. No generic map of arbitrary system fields is accepted.
     */
    public record Snapshot(String appVersion, String osFamily, String osVersion, String architecture,
                           String cpuModel, Integer physicalCores, Integer logicalProcessors,
                           Long memoryTotal, Long memoryAvailable, Long rootVolumeTotal, Long rootVolumeUsable,
                           Integer interfaces, Integer interfacesUp) {
        public Snapshot {
            appVersion = version(appVersion);
            osFamily = family(osFamily);
            osVersion = version(osVersion);
            architecture = DiagnosticReport.architecture(architecture);
            cpuModel = DiagnosticReport.cpuModel(cpuModel);
            physicalCores = positiveCount(physicalCores);
            logicalProcessors = positiveCount(logicalProcessors);
            if (physicalCores != null && logicalProcessors != null && physicalCores > logicalProcessors) {
                physicalCores = null;
            }
            memoryTotal = positiveBytes(memoryTotal);
            memoryAvailable = availableBytes(memoryAvailable, memoryTotal);
            rootVolumeTotal = positiveBytes(rootVolumeTotal);
            rootVolumeUsable = availableBytes(rootVolumeUsable, rootVolumeTotal);
            interfaces = nonnegativeCount(interfaces);
            interfacesUp = nonnegativeCount(interfacesUp);
            if (interfaces == null || interfacesUp != null && interfacesUp > interfaces) interfacesUp = null;
        }
    }

    /** This must run off the event-dispatch thread. Each group can independently be unknown. */
    public static Snapshot collect() {
        checkCancelled();
        SystemInfo si = safely(SystemInfo::new);
        var os = safely(() -> si.getOperatingSystem());
        checkCancelled();
        String family = safely(() -> os.getFamily());
        if (family(family) == null) family = safely(() -> System.getProperty("os.name"));
        String version = safely(() -> os.getVersionInfo().getVersion());
        if (version(version) == null) version = safely(() -> System.getProperty("os.version"));
        String arch = safely(() -> System.getProperty("os.arch"));
        checkCancelled();
        CentralProcessor cpu = safely(() -> si.getHardware().getProcessor());
        // getName is the CPU model, not the processor identifier/serial.
        String model = safely(() -> cpu.getProcessorIdentifier().getName());
        Integer physical = safely(cpu == null ? null : cpu::getPhysicalProcessorCount);
        Integer logical = safely(cpu == null ? null : cpu::getLogicalProcessorCount);
        checkCancelled();
        GlobalMemory memory = safely(() -> si.getHardware().getMemory());
        Long memoryTotal = safely(memory == null ? null : memory::getTotal);
        Long memoryAvailable = safely(memory == null ? null : memory::getAvailable);
        checkCancelled();
        Volume volume = safely(DiagnosticReport::rootVolume);
        checkCancelled();
        Links links = safely(DiagnosticReport::networkLinks);
        checkCancelled();
        return new Snapshot(UiConsts.APP_VERSION, family, version, arch, model, physical, logical,
                memoryTotal, memoryAvailable, volume == null ? null : volume.total(),
                volume == null ? null : volume.usable(), links == null ? null : links.count(),
                links == null ? null : links.up());
    }

    private record Volume(long total, long usable) { }
    private record Links(int count, int up) { }

    private static Volume rootVolume() {
        try {
            // Exactly one root filesystem. Never sum APFS/shared-capacity
            // volumes; on Windows the scope is the current drive's root.
            FileStore store = Files.getFileStore(Path.of(File.separator).toAbsolutePath().getRoot());
            return new Volume(store.getTotalSpace(), store.getUsableSpace());
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private static Links networkLinks() {
        try {
            Enumeration<NetworkInterface> enumeration = NetworkInterface.getNetworkInterfaces();
            if (enumeration == null) return null;
            int count = 0;
            int up = 0;
            while (enumeration.hasMoreElements()) {
                checkCancelled();
                var link = enumeration.nextElement();
                // Only aggregate link state. Never query addresses, names,
                // MAC, routes, DNS, or internet reachability.
                if (!link.isLoopback()) {
                    count++;
                    if (link.isUp()) up++;
                }
            }
            return new Links(count, up);
        } catch (SocketException | SecurityException ignored) {
            return null;
        }
    }

    private static <T> T safely(Supplier<T> read) {
        checkCancelled();
        if (read == null) return null;
        try {
            T value = read.get();
            checkCancelled();
            return value;
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException | LinkageError unavailable) {
            // Exception text can contain local identifiers or paths.
            return null;
        }
    }

    private static void checkCancelled() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    private static String version(String raw) {
        if (raw == null) return null;
        String text = raw.strip();
        return VERSION.matcher(text).matches() && !text.matches("[0-9]{1,3}(?:\\.[0-9]{1,3}){3}") ? text : null;
    }

    private static String family(String raw) {
        if (raw == null) return null;
        String text = raw.toLowerCase(Locale.ROOT).strip();
        if (text.equals("macos") || text.equals("mac os x") || text.equals("darwin")) return "macOS";
        if (text.equals("windows") || text.startsWith("windows ")) return "Windows";
        if (text.equals("linux") || text.startsWith("linux ")) return "Linux";
        if (text.equals("freebsd")) return "FreeBSD";
        if (text.equals("openbsd")) return "OpenBSD";
        if (text.equals("sunos") || text.equals("solaris")) return "Solaris";
        if (text.equals("aix")) return "AIX";
        return null;
    }

    private static String architecture(String raw) {
        if (raw == null) return null;
        return switch (raw.toLowerCase(Locale.ROOT).strip()) {
            case "arm64", "aarch64" -> "arm64";
            case "x86_64", "amd64", "x64" -> "x86_64";
            case "x86", "i386", "i486", "i586", "i686" -> "x86";
            case "arm", "arm32" -> "arm";
            case "riscv64", "ppc64le", "s390x", "loongarch64" -> raw.toLowerCase(Locale.ROOT).strip();
            default -> null;
        };
    }

    private static String cpuModel(String raw) {
        if (raw == null || raw.length() > 180 || raw.chars().anyMatch(Character::isISOControl)) return null;
        String normalized = raw.replaceAll("(?i)\\(R\\)|\\(TM\\)|[®™]", "")
                .replaceFirst("(?i)\\s+@\\s*[0-9]+(?:\\.[0-9]+)?\\s*(?:MHz|GHz)\\s*$", "")
                .strip().replaceAll("\\s+", " ");
        if (PRIVATE_MODEL.matcher(normalized).find() || !CPU_MODEL.matcher(normalized).matches()) return null;
        return normalized;
    }

    private static Integer positiveCount(Integer n) { return n != null && n > 0 ? n : null; }
    private static Integer nonnegativeCount(Integer n) { return n != null && n >= 0 ? n : null; }
    private static Long positiveBytes(Long bytes) { return bytes != null && bytes > 0 ? bytes : null; }
    private static Long availableBytes(Long bytes, Long total) {
        return total != null && bytes != null && bytes >= 0 && bytes <= total ? bytes : null;
    }

    private static Map<String, Object> fields(Snapshot s) {
        var out = new LinkedHashMap<String, Object>();
        out.put("schema_version", 1);
        out.put("app", "MooInfo");
        out.put("app_version", s.appVersion());
        out.put("os_family", s.osFamily());
        out.put("os_version", s.osVersion());
        out.put("architecture", s.architecture());
        out.put("cpu_model", s.cpuModel());
        out.put("cpu_physical_cores", s.physicalCores());
        out.put("cpu_logical_processors", s.logicalProcessors());
        out.put("memory_total_bytes", s.memoryTotal());
        out.put("memory_available_bytes", s.memoryAvailable());
        out.put("memory_used_estimate_bytes", s.memoryAvailable() == null ? null : s.memoryTotal() - s.memoryAvailable());
        out.put("root_volume_total_bytes", s.rootVolumeTotal());
        out.put("root_volume_usable_bytes", s.rootVolumeUsable());
        out.put("storage_scope", "Single root filesystem (Windows: current drive); shared volumes not summed");
        out.put("network_non_loopback_interfaces", s.interfaces());
        out.put("network_up_interfaces", s.interfacesUp());
        out.put("network_scope", "Local interface link state only; not an internet connectivity test");
        return out;
    }

    public static String render(Snapshot snapshot, Format format) {
        Map<String, Object> fields = fields(snapshot);
        return switch (format) {
            case MARKDOWN -> markdown(fields);
            case JSON -> json(fields);
            case CSV -> csv(fields);
        };
    }

    private static String markdown(Map<String, Object> fields) {
        StringBuilder result = new StringBuilder("# MooInfo diagnostic report\n\n")
                .append("Privacy-safe snapshot; unknown values are not estimated except memory used (total minus available).\n\n")
                .append("| Field | Value |\n| --- | --- |\n");
        fields.forEach((field, value) -> result.append("| ").append(markdownCell(field))
                .append(" | ").append(markdownCell(display(value))).append(" |\n"));
        return result.toString();
    }

    private static String json(Map<String, Object> fields) {
        StringBuilder result = new StringBuilder("{\n");
        boolean first = true;
        for (var field : fields.entrySet()) {
            if (!first) result.append(",\n");
            first = false;
            result.append("  ").append(jsonString(field.getKey())).append(": ");
            Object value = field.getValue();
            result.append(value == null ? "null" : value instanceof Number ? value : jsonString(value.toString()));
        }
        return result.append("\n}\n").toString();
    }

    private static String csv(Map<String, Object> fields) {
        StringBuilder result = new StringBuilder("field,value\r\n");
        fields.forEach((field, value) -> result.append(csvCell(field)).append(',')
                .append(csvCell(display(value))).append("\r\n"));
        return result.toString();
    }

    private static String display(Object value) {
        return value == null ? UNKNOWN : value.toString();
    }

    static String markdownCell(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\\", "\\\\").replace("|", "\\|").replace("\r\n", " ")
                .replace("\r", " ").replace("\n", " ");
    }

    static String jsonString(String value) {
        StringBuilder result = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (c < 0x20 || Character.isSurrogate(c)) result.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else result.append(c);
                }
            }
        }
        return result.append('"').toString();
    }

    static String csvCell(String raw) {
        // Spreadsheet apps can evaluate quoted cells beginning with a formula
        // marker, including after whitespace. Force those cells to text.
        String leading = raw.stripLeading();
        if ((!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0)
                || !raw.isEmpty() && (raw.charAt(0) == '\t' || raw.charAt(0) == '\r' || raw.charAt(0) == '\n')) {
            raw = "'" + raw;
        }
        return "\"" + raw.replace("\"", "\"\"") + "\"";
    }

    /** User-selected path only; refuse to overwrite, including symlinks. */
    public static void saveNew(Path destination, String content) throws IOException {
        // Write a new file only. CREATE_NEW provides an atomic existence check.
        Files.writeString(destination, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }
}
