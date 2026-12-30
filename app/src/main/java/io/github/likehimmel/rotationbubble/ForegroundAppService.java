package io.github.likehimmel.rotationbubble;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

import java.lang.ref.WeakReference;

public final class ForegroundAppService extends AccessibilityService {
    private static WeakReference<ForegroundAppService> connection = new WeakReference<>(null);
    static String currentPackage;

    @Override
    protected void onServiceConnected() {
        connection = new WeakReference<>(this);
        updateEventSubscription();
    }

    static void updateEventSubscription() {
        ForegroundAppService service = connection.get();
        if (service == null) return;
        AccessibilityServiceInfo info = service.getServiceInfo();
        boolean enabled = RotationService.isRunning()
                && RotationPreferences.open(service).getBoolean(RotationPreferences.RULES_ENABLED, false);
        int events = enabled ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED : 0;
        if (!enabled) currentPackage = null;
        if (info != null && info.eventTypes != events) {
            info.eventTypes = events;
            service.setServiceInfo(info);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null || !RotationService.isRunning()
                || !RotationPreferences.open(this).getBoolean(RotationPreferences.RULES_ENABLED, false)) {
            return;
        }
        String next = event.getPackageName().toString();
        if (next.equals(currentPackage)) {
            return;
        }
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(next);
        if (getPackageManager().queryIntentActivities(launcher, 0).isEmpty()) {
            return;
        }
        currentPackage = next;
        RotationService.foregroundAppChanged();
    }

    @Override
    public void onInterrupt() {
        currentPackage = null;
        RotationService.foregroundAppChanged();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (connection.get() == this) connection.clear();
        onInterrupt();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (connection.get() == this) connection.clear();
        onInterrupt();
        super.onDestroy();
    }
}
