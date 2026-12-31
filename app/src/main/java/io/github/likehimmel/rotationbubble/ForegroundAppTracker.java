package io.github.likehimmel.rotationbubble;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageEventsQuery;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;

import java.util.Objects;
import java.util.function.Consumer;

final class ForegroundAppTracker {
    private static final long CHECK_INTERVAL_MS = 1800;
    private static final long SCOPED_CHECK_INTERVAL_MS = 450;
    private static final long INITIAL_LOOKBACK_MS = 120_000;
    private static final long ACTIVE_APP_LOOKBACK_MS = 24 * 60 * 60_000L;
    private static final long QUERY_OVERLAP_MS = 2500;
    private final Handler main;
    private final UsageStatsManager usage;
    private final Consumer<String> onAppChanged;
    private Poller active;
    private volatile boolean scopedRotationActive;

    ForegroundAppTracker(Context context, Handler main, Consumer<String> onAppChanged) {
        this.main = main;
        this.usage = context.getSystemService(UsageStatsManager.class);
        this.onAppChanged = onAppChanged;
    }

    static boolean canReadUsage(Context context) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(),
                context.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    void start() {
        if (active != null) return;
        active = newPoller();
        active.worker.post(active);
    }

    private Poller newPoller() {
        HandlerThread thread = new HandlerThread("rotation-usage", Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        return new Poller(thread);
    }

    void identifyCurrentApp(Consumer<String> callback) {
        if (active == null) active = newPoller();
        Poller poller = active;
        poller.worker.post(() -> poller.poll(callback));
    }

    void setScopedRotationActive(boolean enabled) {
        if (scopedRotationActive == enabled) return;
        scopedRotationActive = enabled;
        Poller poller = active;
        if (poller != null) poller.worker.post(poller::scheduleNext);
    }

    void stop() {
        Poller previous = active;
        if (previous == null) return;
        active = null;
        previous.stopped = true;
        previous.worker.removeCallbacks(previous);
        previous.thread.quitSafely();
    }

    private final class Poller implements Runnable {
        private final HandlerThread thread;
        private final Handler worker;
        private final UsageEvents.Event event = new UsageEvents.Event();
        private long lastQuery;
        private long lastResume;
        private String lastPackage;
        private volatile boolean stopped;

        Poller(HandlerThread thread) {
            this.thread = thread;
            Looper looper = thread.getLooper();
            worker = new Handler(looper);
        }

        @Override
        public void run() {
            poll(null);
        }

        private void poll(Consumer<String> callback) {
            if (stopped) return;
            long now = System.currentTimeMillis();
            if (now < lastQuery) {
                lastQuery = 0;
                lastResume = 0;
            }
            long start = lastQuery == 0 ? now - INITIAL_LOOKBACK_MS : lastQuery - QUERY_OVERLAP_MS;
            String current = lastPackage;
            try {
                current = latestApp(start, now, current);
                if (callback != null && current == null) {
                    // An app can already be open for longer than the initial lookup window.
                    current = latestApp(now - ACTIVE_APP_LOOKBACK_MS, start, null);
                }
                lastQuery = now;
            } catch (SecurityException denied) {
                current = null;
            }
            boolean changed = !Objects.equals(current, lastPackage);
            if (changed) lastPackage = current;
            if (changed || callback != null) {
                String next = current;
                main.post(() -> {
                    if (active != this) return;
                    if (changed) onAppChanged.accept(next);
                    if (active == this && callback != null) callback.accept(next);
                });
            }
            scheduleNext();
        }

        private String latestApp(long start, long end, String current) {
            UsageEvents events = query(start, end);
            if (events == null) return null;
            while (events.hasNextEvent() && events.getNextEvent(event)) {
                if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND
                        && event.getTimeStamp() >= lastResume && event.getPackageName() != null) {
                    lastResume = event.getTimeStamp();
                    current = event.getPackageName();
                }
            }
            return current;
        }

        private void scheduleNext() {
            worker.removeCallbacks(this);
            if (!stopped) worker.postDelayed(this,
                    scopedRotationActive ? SCOPED_CHECK_INTERVAL_MS : CHECK_INTERVAL_MS);
        }

        @SuppressWarnings("deprecation")
        private UsageEvents query(long start, long end) {
            if (Build.VERSION.SDK_INT >= 35) {
                return usage.queryEvents(new UsageEventsQuery.Builder(start, end)
                        .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED).build());
            }
            return usage.queryEvents(start, end);
        }
    }
}
