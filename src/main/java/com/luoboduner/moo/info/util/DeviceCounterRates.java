package com.luoboduner.moo.info.util;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deltas on stable device identities. Missing/changed counters are unknown, not zero.
 * One sampler thread owns this instance. Never sum raw counters across topology changes. */
public final class DeviceCounterRates {
    public record Counter(long read, long written, long sourceMillis) {
        boolean valid() { return read >= 0 && written >= 0 && sourceMillis > 0; }
    }
    public record Rate(double readPerSecond, double writtenPerSecond) { }

    private record Sample(Counter counter, long monotonicNanos, long wallMillis) {}
    private final Map<String, Sample> previous = new HashMap<>();
    private final long maxGapMillis;

    public DeviceCounterRates(long maxGapMillis) {
        if (maxGapMillis <= 0) throw new IllegalArgumentException("max gap must be positive");
        this.maxGapMillis = maxGapMillis;
    }

    public Map<String, Rate> update(Map<String, Counter> counters, long nanos, long wallMillis) {
        Map<String, Rate> rates = new LinkedHashMap<>();
        previous.keySet().retainAll(counters.keySet());
        for (var entry : counters.entrySet()) {
            String key = entry.getKey();
            Counter current = entry.getValue();
            if (current == null || !current.valid()) {
                previous.remove(key);
                continue;
            }
            Sample old = previous.put(key, new Sample(current, nanos, wallMillis));
            if (old == null) continue;
            double elapsedMillis = (nanos - old.monotonicNanos) / 1_000_000d;
            long wallGap = wallMillis - old.wallMillis;
            long sourceGap = current.sourceMillis - old.counter.sourceMillis;
            if (elapsedMillis < 100 || elapsedMillis > maxGapMillis || wallGap <= 0 || wallGap > maxGapMillis ||
                    sourceGap <= 0 || sourceGap > maxGapMillis || sourceGap < elapsedMillis * .25 || sourceGap > elapsedMillis * 4 ||
                    Math.abs(wallGap - elapsedMillis) > Math.max(1_000, elapsedMillis * 0.5) ||
                    current.read < old.counter.read || current.written < old.counter.written) continue;
            // A counter subtraction cannot overflow when both nonnegative and monotonic.
            rates.put(key, new Rate((current.read - old.counter.read) * 1000d / elapsedMillis,
                    (current.written - old.counter.written) * 1000d / elapsedMillis));
        }
        return Map.copyOf(rates);
    }

    public void reset() { previous.clear(); }
}
