package com.luoboduner.moo.info.util;

import oshi.hardware.CentralProcessor;

import java.util.*;

/** Pure, locale-independent calculations shared by the CPU and memory pages. */
public final class CpuMemoryMetrics {
    private CpuMemoryMetrics() {}

    public static final double UNKNOWN = Double.NaN;
    private static final long MAX_GAP_MILLIS = 4_000;

    /** OSHI treats idle and I/O wait as non-busy ticks. Reset/wrap/zero delta is unknown. */
    public static double cpuPercent(long[] before, long[] after) {
        int count = CentralProcessor.TickType.values().length;
        if (before == null || after == null || before.length != count || after.length != count) {
            return UNKNOWN;
        }
        double total = 0;
        double idle = 0;
        for (int i = 0; i < count; i++) {
            if (before[i] < 0 || after[i] < before[i]) {
                return UNKNOWN;
            }
            // Both values are non-negative and ordered, so the per-field long
            // subtraction cannot overflow; the sum is deliberately a double.
            long delta = after[i] - before[i];
            total += delta;
            if (i == CentralProcessor.TickType.IDLE.getIndex()
                    || i == CentralProcessor.TickType.IOWAIT.getIndex()) {
                idle += delta;
            }
        }
        return total > 0 ? Math.max(0, Math.min(100, (total - idle) / total * 100)) : UNKNOWN;
    }

    public static boolean continuous(long lastMillis, long lastNanos, long millis, long nanos) {
        if (lastMillis == Long.MIN_VALUE || lastNanos == Long.MIN_VALUE) return false;
        long wallDelta = millis - lastMillis;
        long monotonicDelta = nanos - lastNanos;
        // Check both clocks: some monotonic clocks exclude system sleep.
        return wallDelta > 0 && wallDelta <= MAX_GAP_MILLIS
                && monotonicDelta > 0 && monotonicDelta <= MAX_GAP_MILLIS * 1_000_000L;
    }

    public record Load(double overall, double[] perCore, boolean discontinuity) {
        public Load {
            perCore = perCore.clone();
        }
        @Override public double[] perCore() { return perCore.clone(); }
    }

    /** One worker owns the baseline. A sample is invalidated on topology change or gap. */
    public static final class CpuBaseline {
        private long[] system;
        private long[][] cores;
        private long millis = Long.MIN_VALUE;
        private long nanos = Long.MIN_VALUE;

        public void reset() {
            system = null;
            cores = null;
            millis = Long.MIN_VALUE;
            nanos = Long.MIN_VALUE;
        }

        public Load sample(long wallMillis, long monotonicNanos, long[] systemNow, long[][] coresNow) {
            int count = coresNow == null ? 0 : coresNow.length;
            double[] perCore = new double[count];
            Arrays.fill(perCore, UNKNOWN);
            boolean reset = !continuous(millis, nanos, wallMillis, monotonicNanos)
                    || cores == null || cores.length != count;
            double overall = reset ? UNKNOWN : cpuPercent(system, systemNow);
            if (!reset) {
                for (int i = 0; i < count; i++) perCore[i] = cpuPercent(cores[i], coresNow[i]);
            }
            system = systemNow == null ? null : systemNow.clone();
            cores = coresNow == null ? new long[0][] : Arrays.stream(coresNow)
                    .map(row -> row == null ? null : row.clone()).toArray(long[][]::new);
            millis = wallMillis;
            nanos = monotonicNanos;
            return new Load(overall, perCore, reset || !Double.isFinite(overall));
        }
    }

    public record Core(int index, int efficiencyClass) {}

    /**
     * Use only a complete OSHI topology mapping with a provably compatible
     * logical-index order. A homogeneous/default class is not a P/E signal.
     */
    public static List<Core> cores(
            int count,
            List<CentralProcessor.LogicalProcessor> logical,
            List<CentralProcessor.PhysicalProcessor> physical) {
        count = Math.max(0, count);
        Map<String, Integer> classes = new HashMap<>();
        boolean valid = logical != null && logical.size() == count && physical != null;
        if (physical != null) {
            for (CentralProcessor.PhysicalProcessor core : physical) {
                if (core == null) { valid = false; continue; }
                String key = core.getPhysicalPackageNumber() + ":" + core.getPhysicalProcessorNumber();
                Integer old = classes.put(key, core.getEfficiency());
                if (core.getEfficiency() < 0 || (old != null && old != core.getEfficiency())) valid = false;
            }
        }
        List<Core> result = new ArrayList<>(count);
        Set<Integer> known = new HashSet<>();
        if (valid) {
            for (int i = 0; i < count; i++) {
                CentralProcessor.LogicalProcessor cpu = logical.get(i);
                if (cpu == null || cpu.getProcessorNumber() != i || cpu.getProcessorGroup() != 0) {
                    valid = false;
                    break;
                }
                Integer efficiency = classes.get(cpu.getPhysicalPackageNumber() + ":" + cpu.getPhysicalProcessorNumber());
                if (efficiency == null) { valid = false; break; }
                result.add(new Core(i, efficiency));
                known.add(efficiency);
            }
        }
        if (!valid || known.size() < 2) {
            result.clear();
            for (int i = 0; i < count; i++) result.add(new Core(i, -1));
        }
        return List.copyOf(result);
    }

    public static double percent(long used, long total) {
        if (total <= 0 || used < 0 || used > total) return UNKNOWN;
        return 100.0 * ((double) used / (double) total);
    }

    public static double reportedAverageFrequency(long[] frequencies) {
        if (frequencies == null || frequencies.length == 0) return UNKNOWN;
        double sum = 0;
        int known = 0;
        for (long frequency : frequencies) {
            if (frequency > 0) {
                sum += frequency;
                known++;
            }
        }
        // Do not average a partial list as though it represents all cores.
        return known == frequencies.length ? sum / known : UNKNOWN;
    }

    /** A counter rate with reset/rollover and invalid timing protection. */
    public static double rate(long before, long after, long elapsedNanos, boolean continuous) {
        if (!continuous || elapsedNanos <= 0 || before < 0 || after < before) return UNKNOWN;
        return (after - before) / (elapsedNanos / 1_000_000_000.0);
    }

    public record Usage(long used, long total, boolean known) {
        public static Usage ofUsed(long used, long total) {
            return total >= 0 && used >= 0 && used <= total
                    ? new Usage(used, total, true) : new Usage(0, 0, false);
        }
        public static Usage ofAvailable(long available, long total) {
            return total > 0 && available >= 0 && available <= total
                    ? new Usage(total - available, total, true) : new Usage(0, 0, false);
        }
        public double percent() { return known ? CpuMemoryMetrics.percent(used, total) : UNKNOWN; }
        public long available() { return known ? total - used : 0; }
    }
}
