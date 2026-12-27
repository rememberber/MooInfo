package com.luoboduner.moo.info.util;

import com.alibaba.fastjson.JSON;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticReportTest {
    @TempDir Path temporary;

    private static DiagnosticReport.Snapshot fixture() {
        return new DiagnosticReport.Snapshot("1.2.0", "Mac OS X", "27.0.1", "aarch64",
                "Apple M6", 10, 12, 32_000_000_000L, 20_000_000_000L,
                1_000_000_000_000L, 400_000_000_000L, 4, 2);
    }

    @Test
    void exportsKnownFieldsAndOneCapacityOnly() {
        var report = fixture();
        String markdown = DiagnosticReport.render(report, DiagnosticReport.Format.MARKDOWN);
        assertTrue(markdown.startsWith("# MooInfo diagnostic report\n"));
        assertTrue(markdown.contains("| cpu_model | Apple M6 |"));
        assertTrue(markdown.contains("| memory_used_estimate_bytes | 12000000000 |"));
        assertTrue(markdown.contains("| root_volume_total_bytes | 1000000000000 |"));
        assertTrue(markdown.contains("shared volumes not summed"));

        var json = JSON.parseObject(DiagnosticReport.render(report, DiagnosticReport.Format.JSON));
        assertEquals(Set.of("schema_version", "app", "app_version", "os_family", "os_version", "architecture",
                "cpu_model", "cpu_physical_cores", "cpu_logical_processors", "memory_total_bytes",
                "memory_available_bytes", "memory_used_estimate_bytes", "root_volume_total_bytes",
                "root_volume_usable_bytes", "storage_scope", "network_non_loopback_interfaces",
                "network_up_interfaces", "network_scope"), json.keySet());
        assertEquals("macOS", json.getString("os_family"));
        assertEquals("arm64", json.getString("architecture"));
        assertEquals(12_000_000_000L, json.getLongValue("memory_used_estimate_bytes"));
        assertEquals(2, json.getIntValue("network_up_interfaces"));

        String csv = DiagnosticReport.render(report, DiagnosticReport.Format.CSV);
        assertTrue(csv.startsWith("field,value\r\n"));
        assertTrue(csv.contains("\"memory_total_bytes\",\"32000000000\"\r\n"));
        assertTrue(csv.contains("\"cpu_model\",\"Apple M6\"\r\n"));
        assertEquals(json.keySet().size() + 1, csv.lines().count());
    }

    @Test
    void unknownAndInconsistentDataAreNotInvented() {
        var report = new DiagnosticReport.Snapshot(null, "Other", "invalid", "other", "Unknown",
                12, 4, 100L, 200L, 0L, 200L, 1, 4);
        var json = JSON.parseObject(DiagnosticReport.render(report, DiagnosticReport.Format.JSON));
        assertNull(json.get("os_family"));
        assertNull(json.get("cpu_physical_cores"));
        assertEquals(4, json.getIntValue("cpu_logical_processors"));
        assertNull(json.get("memory_available_bytes"));
        assertNull(json.get("memory_used_estimate_bytes"));
        assertNull(json.get("root_volume_total_bytes"));
        assertNull(json.get("network_up_interfaces"));
        assertTrue(DiagnosticReport.render(report, DiagnosticReport.Format.MARKDOWN)
                .contains("| root_volume_total_bytes | Unknown |"));
        assertTrue(DiagnosticReport.render(report, DiagnosticReport.Format.CSV)
                .contains("\"network_up_interfaces\",\"Unknown\""));
    }

    @Test
    void suspectIdentifiersNeverAppearInAnyRenderedFormat() {
        String[] mockSecrets = {"/Users/FakePrivateAlias/doc", "fake-pc.local",
                "aa:bb:cc:dd:ee:ff", "198.51.100.4", "FAKE_PASSWORD=secret",
                "CPU serial 123456789abcdef", "Apple M6\nFakePrivateAlias"};
        for (String value : mockSecrets) {
            var report = new DiagnosticReport.Snapshot(value, value, value, value, value, null, null,
                    null, null, null, null, null, null);
            for (var format : DiagnosticReport.Format.values()) {
                String output = DiagnosticReport.render(report, format);
                assertFalse(output.contains(value), "Identifier leaked in " + format);
                assertFalse(output.contains("FakePrivateAlias"));
            }
            assertNull(report.cpuModel());
            assertNull(report.appVersion());
            assertNull(report.architecture());
        }
    }

    @Test
    void knownCpuModelsNormalizeWithoutRetainingArbitraryText() {
        var intel = new DiagnosticReport.Snapshot("1.2.0", "Windows 11", "10.0", "amd64",
                "Intel(R) Core(TM) i7-12700K CPU @ 3.60GHz", 8, 16, null, null, null, null, null, null);
        assertEquals("Intel Core i7-12700K CPU", intel.cpuModel());
        assertEquals("Windows", intel.osFamily());
        assertEquals("x86_64", intel.architecture());

        var amd = new DiagnosticReport.Snapshot("1.2.0", "Linux", "6.10.1", "x86_64",
                "AMD Ryzen 7 7800X3D 8-Core Processor", 8, 16, null, null, null, null, null, null);
        assertEquals("AMD Ryzen 7 7800X3D 8-Core Processor", amd.cpuModel());
    }

    @Test
    void outputEscapesJsonMarkdownAndCsvFormulaMarkers() {
        String sample = "quote\"slash\\tab\tnew\nline𐐀";
        assertEquals(sample, JSON.parseObject("{\"value\":" + DiagnosticReport.jsonString(sample) + "}")
                .getString("value"));
        assertEquals("a\\|b&lt;c&gt;&amp;d e", DiagnosticReport.markdownCell("a|b<c>&d\ne"));
        assertEquals("\"a,b\"\"c\"", DiagnosticReport.csvCell("a,b\"c"));
        for (String formula : new String[]{"=1+1", "+SUM(A1)", "-4", "@x", " \t=1", "\tvalue", "\r=1"}) {
            assertTrue(DiagnosticReport.csvCell(formula).startsWith("\"'"));
        }
        assertEquals("\"Apple M6\"", DiagnosticReport.csvCell("Apple M6"));
    }

    @Test
    void savingUsesExactPreviewAndRefusesOverwrite() throws Exception {
        Path file = temporary.resolve("fixture.json");
        String expected = DiagnosticReport.render(fixture(), DiagnosticReport.Format.JSON);
        DiagnosticReport.saveNew(file, expected);
        assertEquals(expected, Files.readString(file));
        assertThrows(FileAlreadyExistsException.class, () -> DiagnosticReport.saveNew(file, "changed"));
        assertEquals(expected, Files.readString(file));
    }
}
