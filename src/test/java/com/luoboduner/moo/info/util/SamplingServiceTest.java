package com.luoboduner.moo.info.util;

import org.junit.jupiter.api.Test;
import javax.swing.SwingUtilities;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class SamplingServiceTest {
    @Test void hiddenPagesAndStalePublicationCannotResumeOrOverwrite() throws Exception {
        CountDownLatch started=new CountDownLatch(1), finish=new CountDownLatch(1);
        AtomicInteger rendered=new AtomicInteger(), visibleRenders=new AtomicInteger();
        AtomicLong generation=new AtomicLong(-1);
        try {
            SamplingService.setWindowVisible(true);SamplingService.setPaused(false);
            SamplingService.activate("test-a");
            SamplingService.register("test-a",0,()->{
                started.countDown();
                try{finish.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                SamplingService.publish("test-a",rendered::incrementAndGet);
            });
            assertTrue(started.await(2,TimeUnit.SECONDS));
            SamplingService.register("test-b",0,()->{
                generation.set(SamplingService.generation("test-b"));
                SamplingService.publish("test-b",visibleRenders::incrementAndGet);
            });
            SamplingService.activate("test-b");finish.countDown();
            await(()->SamplingService.status("test-b").completed()==1);
            await(()->!SamplingService.status("test-a").running());
            assertEquals(0,rendered.get());assertEquals(1,visibleRenders.get());assertTrue(generation.get()>=0);
            long first=generation.get();
            SamplingService.setPaused(true);
            SamplingService.refresh("test-a");Thread.sleep(220);
            assertEquals(0,rendered.get());assertEquals(1,visibleRenders.get());
            SamplingService.refresh("test-b");
            await(()->SamplingService.status("test-b").completed()==2);
            assertTrue(generation.get()>first);assertEquals(2,visibleRenders.get());
            SamplingService.setWindowVisible(false);SamplingService.refresh("test-b");
            Thread.sleep(350);assertEquals(2,visibleRenders.get());
            SamplingService.setPaused(false);SamplingService.setWindowVisible(true);
            await(()->visibleRenders.get()==3 && SamplingService.status("test-b").completed()==3);
        } finally {
            finish.countDown();SamplingService.activate("");SamplingService.setPaused(false);SamplingService.setWindowVisible(true);
        }
    }
    @Test void errorsDoNotBlockManualRetryAndStatusReflectsEdtRender() throws Exception{
        AtomicBoolean fail=new AtomicBoolean(true);
        AtomicInteger renders=new AtomicInteger();
        try {
            SamplingService.activate("test-c");
            SamplingService.register("test-c",0,()->{
                if(fail.getAndSet(false)) throw new IllegalStateException("synthetic failure");
                SamplingService.publish("test-c",()->{assertTrue(SwingUtilities.isEventDispatchThread());renders.incrementAndGet();});
            });
            await(()->SamplingService.status("test-c").error()!=null);
            assertEquals(0,SamplingService.status("test-c").completed());
            SamplingService.refresh("test-c");
            await(()->SamplingService.status("test-c").completed()==1);
            assertNull(SamplingService.status("test-c").error());assertEquals(1,renders.get());
        } finally {SamplingService.activate("");}
    }
    private static void await(java.util.function.BooleanSupplier condition)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(!condition.getAsBoolean()&&System.nanoTime()<deadline)Thread.sleep(25);
        assertTrue(condition.getAsBoolean(),"sampler state timeout");
    }
}
