package com.luoboduner.moo.info.util;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class DeviceCounterRatesTest {
    @Test void deltasArePerDeviceAndNewOrRemovedDevicesDoNotSpike() {
        DeviceCounterRates sampler=new DeviceCounterRates(5_000);
        assertTrue(sampler.update(Map.of("a",c(100,100,1000),"old",c(999999,999999,1000)),1_000_000_000L,1000).isEmpty());
        var second=sampler.update(Map.of("a",c(1100,2100,2000),"new",c(999999999,999999999,2000)),2_000_000_000L,2000);
        assertEquals(1,second.size());
        assertEquals(1000d,second.get("a").readPerSecond());
        assertEquals(2000d,second.get("a").writtenPerSecond());
        assertFalse(second.containsKey("new"));
        assertFalse(second.containsKey("old"));
        assertFalse(sampler.update(Map.of("old",c(999999999,999999999,3000)),3_000_000_000L,3000).containsKey("old"));
    }
    @Test void resetStaleCounterAndSleepGapAreUnknown() {
        DeviceCounterRates sampler=new DeviceCounterRates(5_000);
        sampler.update(Map.of("a",c(1000,1000,1000)),1_000_000_000L,1000);
        assertTrue(sampler.update(Map.of("a",c(10,20,2000)),2_000_000_000L,2000).isEmpty());
        assertTrue(sampler.update(Map.of("a",c(20,30,2000)),3_000_000_000L,3000).isEmpty());
        assertTrue(sampler.update(Map.of("a",c(10000,10000,9000)),4_000_000_000L,9000).isEmpty());
        var next=sampler.update(Map.of("a",c(11000,12000,10000)),5_000_000_000L,10000);
        assertEquals(1000d,next.get("a").readPerSecond());
        assertEquals(2000d,next.get("a").writtenPerSecond());
    }
    private static DeviceCounterRates.Counter c(long read,long write,long time){return new DeviceCounterRates.Counter(read,write,time);}
}
