package com.luoboduner.moo.info.ui.form;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.table.TableRowSorter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.luoboduner.moo.info.ui.form.ProcessesForm.*;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic fixtures only: no native process enumeration, variable snapshot, or clipboard access. */
class InspectionModelsTest {
    private static final String[] HEADERS = {"Icon", "PID", "PPID", "Threads", "CPU", "Lifetime", "VSZ", "RSS", "Memory", "Name"};

    @Test
    void deltaRequiresSamePidAndStartTimeWithMonotonicCounters() {
        ProcessIdentity old = new ProcessIdentity(100, 1_000);
        ProcessIdentity reused = new ProcessIdentity(100, 8_000);
        ProcessIdentity unknown = new ProcessIdentity(101, 0);
        Counters before = new Counters(100, 200, 1_000);
        Counters after = new Counters(150, 350, 1_500);
        assertNull(cpuBetween(old, after, Map.of())); // first sample must be unknown
        assertEquals(0.4, cpuBetween(old, after, Map.of(old, before)), 1e-12);
        assertNull(cpuBetween(reused, after, Map.of(old, before))); // PID reused
        assertNull(cpuBetween(old, after, baselineFor(Map.of(old, before), 5, 6, 1_000))); // tab/pause generation changed
        assertNull(cpuBetween(old, after, baselineFor(Map.of(old, before), 5, 5, 31_000_000_000L))); // long gap
        assertEquals(0.4, cpuBetween(old, after, baselineFor(Map.of(old, before), 5, 5, 1_000)), 1e-12);
        assertNull(cpuBetween(unknown, after, Map.of(unknown, before))); // cannot identify process lifetime
        assertNull(cpuBetween(old, new Counters(99, 400, 1_500), Map.of(old, before)));
        assertNull(cpuBetween(old, new Counters(150, 350, 1_000), Map.of(old, before)));
        assertNull(lifetime(new Counters(10, 20, 0)));
        assertEquals(0.3, lifetime(before), 1e-12);
    }

    @Test
    void modelIsTypedReadOnlyNumericallySortableAndUsesOneSnapshotEvent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ProcessTableModel model = new ProcessTableModel(HEADERS, true);
            ProcessIdentity first = new ProcessIdentity(10, 10_000);
            ProcessIdentity second = new ProcessIdentity(20, 20_000);
            ProcessIdentity unknown = new ProcessIdentity(30, 0);
            List<ProcessRow> rows = List.of(
                    row(first, 0.9, 2_000_000_000L, "Large"),
                    row(second, 0.1, 500_000_000L, "Small"),
                    row(unknown, null, 9_000L, "Unknown"));
            AtomicInteger events = new AtomicInteger();
            model.addTableModelListener(e -> events.incrementAndGet());
            model.replace(rows, 8);
            assertEquals(1, events.get());
            assertEquals(Integer.class, model.getColumnClass(1));
            assertEquals(Double.class, model.getColumnClass(4));
            assertEquals(Long.class, model.getColumnClass(7));
            assertFalse(model.isCellEditable(0, 4));
            assertEquals(90d, model.getValueAt(0, 4));
            assertNull(model.getValueAt(2, 4));
            assertEquals(2_000_000_000L, model.getValueAt(0, 7));
            TableRowSorter<ProcessTableModel> sorter = new TableRowSorter<>(model);
            sorter.setSortKeys(List.of(new RowSorter.SortKey(7, SortOrder.DESCENDING)));
            assertEquals(first.pid(), model.getValueAt(sorter.convertRowIndexToModel(0), 1));
            assertEquals(second.pid(), model.getValueAt(sorter.convertRowIndexToModel(1), 1));
            model.setPerCore(false);
            assertEquals(11.25d, model.getValueAt(0, 4));
            assertEquals(2, events.get());
            assertEquals(0, model.indexOf(first));
            assertEquals(-1, model.indexOf(unknown));
        });
    }

    @Test
    void selectionIdentityFollowsReorderButRejectsReusedPid() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ProcessTableModel model = new ProcessTableModel(HEADERS, true);
            ProcessIdentity selected = new ProcessIdentity(77, 1_000);
            ProcessIdentity other = new ProcessIdentity(88, 2_000);
            model.replace(List.of(row(selected, .1, 100, "A"), row(other, .2, 200, "B")), 4);
            assertEquals(0, model.indexOf(selected));
            model.replace(List.of(row(other, .2, 200, "B"), row(selected, .1, 100, "A")), 4);
            assertEquals(1, model.indexOf(selected));
            ProcessIdentity reused = new ProcessIdentity(77, 9_000);
            model.replace(List.of(row(reused, null, 300, "C"), row(other, .2, 200, "B")), 4);
            assertEquals(-1, model.indexOf(selected));
            assertEquals(0, model.indexOf(reused));
        });
    }

    @Test
    void variablesTableNeverContainsRealValuesAndSelectionMapsToExactKey() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            VariablesForm.VariableModel model = new VariablesForm.VariableModel(new String[]{"Key", "Value"}, "[masked]");
            Map<String, String> fixtures = Map.of("Z_PATH", "fixture-not-a-secret-path", "A_TOKEN", "fixture-not-a-secret-token", "EMPTY", "");
            model.replace(fixtures);
            assertEquals(3, model.getRowCount());
            for (int i = 0; i < model.getRowCount(); i++) {
                assertEquals("[masked]", model.getValueAt(i, 1));
                assertFalse(model.isCellEditable(i, 0));
                assertFalse(model.isCellEditable(i, 1));
            }
            JTable table = new JTable(model);
            TableRowSorter<VariablesForm.VariableModel> sorter = new TableRowSorter<>(model);
            sorter.setSortable(1, false);
            sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
            table.setRowSorter(sorter);
            table.setRowSelectionInterval(0, 0);
            String key = model.key(table.convertRowIndexToModel(table.getSelectedRow()));
            assertEquals("Z_PATH", key);
            assertEquals(fixtures.get(key), model.value(key));
            assertEquals("", model.value("EMPTY"));
            assertNull(model.value("missing"));
            model.replace(Map.of("A_TOKEN", "fixture-rotated"));
            assertNull(model.value("Z_PATH"));
            assertEquals("[masked]", model.getValueAt(0, 1));
        });
    }

    @Test
    void longValuePreviewIsBoundedWithoutSplittingSurrogatePair() {
        String fixture = "x".repeat(8191) + "\uD83D\uDE00" + "suffix";
        String preview = VariablesForm.previewValue(fixture);
        assertEquals(8192, preview.length());
        assertTrue(preview.endsWith("…"));
        assertFalse(Character.isHighSurrogate(preview.charAt(preview.length() - 2)));
        assertEquals("fixture", VariablesForm.previewValue("fixture"));
    }

    private static ProcessRow row(ProcessIdentity id, Double cpu, long memory, String name) {
        ProcessSample sample = new ProcessSample(id, 1, 3, name, memory * 3, memory, "RUNNING", new Counters(1, 2, 3));
        return new ProcessRow(sample, cpu, .5, 1d, null);
    }
}
