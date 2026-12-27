package com.luoboduner.moo.info.util;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Single bounded, page-aware sampler. A static page (interval zero) samples on entry/manual refresh. */
public final class SamplingService {
    public record Status(Instant lastSuccess, boolean running, String error, long completed) {}
    private static final Object LOCK = new Object();
    private static final Map<String, Job> jobs = new java.util.HashMap<>();
    private static String active = "";
    private static boolean paused, visible = true;
    private static long generation;
    private static final class Context {
        final String id; final long generation;
        final java.util.List<Runnable> renders = new java.util.ArrayList<>();
        Context(String id,long generation){this.id=id;this.generation=generation;}
    }
    private static final ThreadLocal<Context> samplingContext = new ThreadLocal<>();
    private static final AtomicInteger THREADS = new AtomicInteger();
    private static Thread daemon(Runnable r) {
        Thread t = new Thread(r, "mooinfo-sampler-" + THREADS.incrementAndGet());
        t.setDaemon(true); return t;
    }
    private static final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(SamplingService::daemon);
    private static final ExecutorService workers = Executors.newFixedThreadPool(2, SamplingService::daemon);
    static { clock.scheduleWithFixedDelay(SamplingService::tick, 0, 180, TimeUnit.MILLISECONDS); }
    private SamplingService() {}
    private static final class Job {
        final long intervalNanos; final Runnable run;
        long started, completed; boolean running, requested = true, manual;
        Instant lastSuccess; String error;
        Job(long millis, Runnable run) { intervalNanos = TimeUnit.MILLISECONDS.toNanos(millis); this.run = run; }
    }
    public static void register(String pageId, long intervalMillis, Runnable backgroundSampler) {
        if (pageId == null || pageId.isBlank() || intervalMillis < 0 || backgroundSampler == null)
            throw new IllegalArgumentException("Invalid page sampler");
        synchronized (LOCK) {
            if (jobs.containsKey(pageId)) return;
            jobs.put(pageId, new Job(intervalMillis, backgroundSampler));
        }
        tick();
    }
    public static void activate(String pageId) {
        synchronized (LOCK) {
            if (!active.equals(pageId)) {
                Job previous = jobs.get(active);
                if (previous != null) previous.manual = false;
                active = pageId; generation++;
                Job next = jobs.get(active);
                if (next != null) next.requested = true;
            }
        }
        tick();
    }
    public static void refresh(String pageId) {
        synchronized (LOCK) {
            if (!active.equals(pageId)) return;
            Job j = jobs.get(pageId); if (j == null) return;
            j.requested = true; j.manual = true;
        }
        tick();
    }
    public static void setPaused(boolean value) {
        synchronized (LOCK) {
            if (paused == value) return;
            paused = value; generation++;
            if (!paused) requestActive();
        }
        tick();
    }
    public static boolean isPaused() { synchronized (LOCK) { return paused; } }
    public static void setWindowVisible(boolean value) {
        synchronized (LOCK) {
            if (visible == value) return;
            visible = value; generation++;
            if (visible) requestActive();
        }
        tick();
    }
    public static boolean isWindowVisible() { synchronized (LOCK) { return visible; } }
    private static void requestActive() { Job j = jobs.get(active); if (j != null) j.requested = true; }
    public static Status status(String id) {
        synchronized (LOCK) {
            Job j = jobs.get(id); return j == null ? new Status(null,false,null,0) :
                new Status(j.lastSuccess,j.running,j.error,j.completed);
        }
    }
    private static void tick() {
        synchronized (LOCK) {
            if (!visible || workers.isShutdown()) return;
            String id = active; Job j = jobs.get(id);
            if (j == null || j.running || (paused && !j.manual)) return;
            long now = System.nanoTime();
            if (!j.requested && (j.intervalNanos == 0 || now - j.started < j.intervalNanos)) return;
            j.running = true;
            workers.execute(() -> sample(id,j));
        }
    }
    private static void sample(String id, Job j) {
        final Context context;
        synchronized (LOCK) {
            if (!active.equals(id) || !visible || (paused && !j.manual)) {
                j.running = false; return;
            }
            j.started = System.nanoTime(); j.requested = false; j.manual = false;
            context = new Context(id,generation);
            samplingContext.set(context);
        }
        String error = null;
        try { j.run.run(); }
        catch (Exception | LinkageError e) { error = e.getClass().getSimpleName(); }
        finally {
            samplingContext.remove();
            final String sampleError=error;
            // Complete the generation only after the EDT has rendered its immutable snapshots.
            javax.swing.SwingUtilities.invokeLater(() -> finish(j,context,sampleError));
        }
    }
    private static void finish(Job j,Context context,String error) {
        try {
            synchronized (LOCK) { if (!visible || !active.equals(context.id) || generation != context.generation) return; }
            try { for(Runnable render: context.renders) render.run(); }
            catch (RuntimeException e) { if(error==null)error=e.getClass().getSimpleName(); }
            synchronized (LOCK) {
                if (generation==context.generation && active.equals(context.id)) {
                    j.error=error;
                    if(error==null){j.lastSuccess=Instant.now();j.completed++;}
                }
            }
        } finally { synchronized(LOCK){j.running=false;} }
    }
    /** Enqueue a snapshot for the still-active generation, published on the EDT after collection. */
    public static void publish(String id,Runnable render) {
        Context context=samplingContext.get();
        if(context!=null && context.id.equals(id) && render!=null)context.renders.add(render);
    }
    /** Reset rate baselines after any pause, page switch or visibility change. */
    public static long generation(String id) {
        Context context=samplingContext.get();
        return context!=null && context.id.equals(id)?context.generation:-1;
    }
    public static void shutdown() { synchronized (LOCK) { visible = false; clock.shutdownNow(); workers.shutdownNow(); } }
}
