package com.luoboduner.moo.info.util;

import org.jfree.data.time.TimeSeriesCollection;
import org.junit.jupiter.api.Test;
import oshi.hardware.CentralProcessor;

import javax.swing.*;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class CpuMemoryMetricsTest {
    private static long[] ticks(long user, long idle, long wait) {
        long[] ticks = new long[CentralProcessor.TickType.values().length];
        ticks[CentralProcessor.TickType.USER.getIndex()] = user;
        ticks[CentralProcessor.TickType.IDLE.getIndex()] = idle;
        ticks[CentralProcessor.TickType.IOWAIT.getIndex()] = wait;
        return ticks;
    }

    @Test
    void firstIntervalZeroDeltaResetAndLargeTicksNeverInventUsage() {
        long[] first = ticks(10,20,4);
        assertTrue(Double.isNaN(CpuMemoryMetrics.cpuPercent(null, first)));
        assertTrue(Double.isNaN(CpuMemoryMetrics.cpuPercent(first, first)));
        assertTrue(Double.isNaN(CpuMemoryMetrics.cpuPercent(first, ticks(9,21,5))));
        assertTrue(Double.isNaN(CpuMemoryMetrics.cpuPercent(first,new long[2])));
        assertEquals(50, CpuMemoryMetrics.cpuPercent(first,ticks(20,28,6)), 1e-9);
        assertEquals(0, CpuMemoryMetrics.cpuPercent(first,ticks(10,30,14)), 1e-9);
        assertEquals(100, CpuMemoryMetrics.cpuPercent(first,ticks(20,20,4)), 1e-9);
        assertEquals(50, CpuMemoryMetrics.cpuPercent(ticks(0,0,0),
                ticks(Long.MAX_VALUE,Long.MAX_VALUE,0)), 1e-9);
    }

    @Test
    void coherentBaselineResetsBothClocksAndTopologyAndClonesCounters() {
        CpuMemoryMetrics.CpuBaseline baseline = new CpuMemoryMetrics.CpuBaseline();
        long[] sys = ticks(100,100,0);
        long[][] cores = {ticks(50,50,0),ticks(50,50,0)};
        CpuMemoryMetrics.Load first = baseline.sample(1000,1_000_000_000L,sys,cores);
        assertTrue(Double.isNaN(first.overall()));
        assertTrue(Double.isNaN(first.perCore()[0]));
        // Simulate OSHI/test-array reuse; prior snapshot must not be aliased.
        sys[0] = 110;
        CpuMemoryMetrics.Load second = baseline.sample(2000,2_000_000_000L,ticks(120,120,0),
                new long[][] {ticks(70,50,0),ticks(50,70,0)});
        assertEquals(50, second.overall(),1e-9);
        assertArrayEquals(new double[]{100,0},second.perCore(),1e-9);
        assertTrue(Double.isNaN(baseline.sample(8000,3_000_000_000L,ticks(140,140,0),
                new long[][]{ticks(80,60,0),ticks(60,80,0)}).overall()));
        assertTrue(Double.isNaN(baseline.sample(9000,4_000_000_000L,ticks(150,150,0),
                new long[][]{ticks(90,70,0)}).overall()));
        assertTrue(Double.isNaN(baseline.sample(7000,5_000_000_000L,ticks(160,160,0),
                new long[][]{ticks(95,75,0)}).overall()));
        baseline.reset(); // page activation/pause generation changed
        assertTrue(Double.isNaN(baseline.sample(8000,6_000_000_000L,ticks(170,170,0),
                new long[][]{ticks(100,80,0)}).overall()));
    }

    @Test
    void onlyCompleteOshiTopologyProducesHeterogeneousCoreLabels() {
        var logical = List.of(new CentralProcessor.LogicalProcessor(0,0,0),
                new CentralProcessor.LogicalProcessor(1,1,0));
        var physical = List.of(new CentralProcessor.PhysicalProcessor(0,0,0,"fixture.e"),
                new CentralProcessor.PhysicalProcessor(0,1,1,"fixture.p"));
        assertEquals(List.of(new CpuMemoryMetrics.Core(0,0),new CpuMemoryMetrics.Core(1,1)),
                CpuMemoryMetrics.cores(2,logical,physical));
        assertEquals(List.of(new CpuMemoryMetrics.Core(0,-1),new CpuMemoryMetrics.Core(1,-1)),
                CpuMemoryMetrics.cores(2,logical,List.of(physical.getFirst())));
        assertEquals(List.of(new CpuMemoryMetrics.Core(0,-1),new CpuMemoryMetrics.Core(1,-1)),
                CpuMemoryMetrics.cores(2,logical.reversed(),physical));
        assertEquals(List.of(new CpuMemoryMetrics.Core(0,-1),new CpuMemoryMetrics.Core(1,-1)),
                CpuMemoryMetrics.cores(2,logical,List.of(new CentralProcessor.PhysicalProcessor(0,0),
                        new CentralProcessor.PhysicalProcessor(0,1))));
    }

    @Test
    void memoryMathDoesNotOverflowOrClaimInvalidCapacityAndCounters() {
        assertEquals(50,CpuMemoryMetrics.percent(Long.MAX_VALUE/2,Long.MAX_VALUE),1e-9);
        assertTrue(Double.isNaN(CpuMemoryMetrics.percent(0,0)));
        assertTrue(Double.isNaN(CpuMemoryMetrics.percent(-1,10)));
        assertTrue(Double.isNaN(CpuMemoryMetrics.percent(11,10)));
        assertFalse(CpuMemoryMetrics.Usage.ofAvailable(200,100).known());
        assertFalse(CpuMemoryMetrics.Usage.ofAvailable(-1,100).known());
        assertEquals(60,CpuMemoryMetrics.Usage.ofAvailable(40,100).used());
        assertTrue(CpuMemoryMetrics.Usage.ofUsed(0,0).known());
        assertTrue(Double.isNaN(CpuMemoryMetrics.Usage.ofUsed(0,0).percent()));
        assertTrue(Double.isNaN(CpuMemoryMetrics.reportedAverageFrequency(new long[]{1000,-1})));
        assertEquals(1500,CpuMemoryMetrics.reportedAverageFrequency(new long[]{1000,2000}),1e-9);
        assertTrue(Double.isNaN(CpuMemoryMetrics.rate(10,0,1_000_000_000L,true)));
        assertTrue(Double.isNaN(CpuMemoryMetrics.rate(0,10,1_000_000_000L,false)));
        assertEquals(5,CpuMemoryMetrics.rate(0,10,2_000_000_000L,true),1e-9);
    }

    @Test
    void localeFormattingNeverFeedsBackIntoMathAndHtmlIsEscaped() {
        Locale old = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("50,0%", MetricCards.percent(50));
            assertEquals("N/A",MetricCards.percent(Double.NaN));
            assertEquals(50, CpuMemoryMetrics.cpuPercent(ticks(0,0,0),ticks(10,10,0)),1e-9);
            assertEquals("&lt;fixture&gt; &amp;",MetricCards.html("<fixture> &"));
        } finally { Locale.setDefault(old); }
    }

    @Test
    void trendUsesActual60SecondWindowAndNullGapsNotZeroBackfill() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            MetricTrend trend = new MetricTrend("fixture");
            long now = 1_800_000_000_000L;
            trend.append(now,true,Double.NaN);
            trend.append(now+1000,false,60);
            trend.append(now+5000,true,70);
            var plot = trend.getPanel().getChart().getXYPlot();
            var data = (TimeSeriesCollection)plot.getDataset();
            assertEquals(4,data.getItemCount(0));
            assertNull(data.getY(0,0)); assertEquals(60,data.getYValue(0,1),1e-9);
            assertNull(data.getY(0,2)); assertEquals(70,data.getYValue(0,3),1e-9);
            assertEquals(now+5000-60000,plot.getDomainAxis().getLowerBound(),1e-9);
            assertEquals(now+5000,plot.getDomainAxis().getUpperBound(),1e-9);
            assertEquals(0,plot.getRangeAxis().getLowerBound(),1e-9);
            assertEquals(100,plot.getRangeAxis().getUpperBound(),1e-9);
            trend.append(now-1000,true,Double.NaN);
            assertEquals(1,data.getItemCount(0));
            assertNull(data.getY(0,0));
        });
    }
}
