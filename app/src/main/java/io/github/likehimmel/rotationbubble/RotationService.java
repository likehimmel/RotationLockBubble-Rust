package io.github.likehimmel.rotationbubble;

import android.app.KeyguardManager;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Insets;
import android.database.ContentObserver;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.Objects;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

public final class RotationService extends Service implements DisplayManager.DisplayListener {
    static final String LOG_TAG = "RotationBubble";
    static final String CHANNEL = "manual_rotation";
    private static final String STOP = "io.github.likehimmel.rotationbubble.STOP";
    private static final String RESUME = "io.github.likehimmel.rotationbubble.RESUME";
    private static final int NOTIFICATION_ID = 1;
    private static final long STABLE_MS = 180;
    private static final long DISPLAY_SETTLE_MS = 320;
    private static final long PREFERENCE_RESPONSE_MS = 650;
    private static final long HOLD_RESPONSE_MS = 1100;
    private static final long UNTRACKED_HOLD_MS = 60_000;
    private static final long RESTORE_PERMISSION_WAIT_MS = 10_000;
    private static final long UNLOCK_SETTLE_MS = 650;
    private static final int REARM_DEGREES = 14;
    private static WeakReference<RotationService> running = new WeakReference<>(null);
    private static WeakReference<Runnable> stateListener = new WeakReference<>(null);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable settle = this::actOnCandidate;
    private final Runnable expire = this::hideBubble;
    private final Runnable tryWindowRotation = this::tryWindowRotation;
    private final Runnable checkManualRotation = this::checkManualRotation;
    private final Runnable expireUntrackedHold = this::finishUntrackedHold;
    private final Runnable finishPermissionRestore = this::finishPermissionRestore;
    private final Runnable refreshAfterUnlock = this::refresh;
    private final ContentObserver autoRotateObserver = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) {
            refresh();
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = this::onPreferenceChanged;
    private final AppOpsManager.OnOpChangedListener permissionListener = (op, pkg) -> main.post(this::onPermissionChanged);

    private void onPreferenceChanged(SharedPreferences store, String key) {
        if (LANGUAGE.equals(key)) {
            labels = AppConfiguration.localized(this, preferences, false);
            ensureNotificationChannel(labels);
            if (running.get() == this) {
                getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
            }
            if (showing || holding) updateOverlay();
            return;
        }
        if (NOTIFICATION_SHORTCUT.equals(key) && running.get() == this) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
            return;
        }
        if (key != null) {
            if (key.startsWith(ADAPTIVE_CORNER_KEY)) {
                if (usesAdaptivePosition(preferences) && (showing || holding)) {
                    stopLiveOverlay();
                    if (overlay != null) overlay.clearLensFrame();
                    updateOverlay();
                }
                return;
            }
            switch (key) {
                case THEME:
                    if (preferences.getInt(THEME, 0) != 1) LensProjectionService.stop(this);
                    if (showing || holding) updateOverlay();
                    return;
                case SIZE: case POSITION: case POSITION_X: case POSITION_Y: case BEHIND_KEYBOARD:
                    stopLiveOverlay();
                    if (overlay != null) overlay.clearLensFrame();
                    if (showing || holding) updateOverlay();
                    return;
                case BACKGROUND: case FOREGROUND: case ICON: case GLASS_BLUR: case GLASS_TINT: case GLASS_LENS:
                    if (showing || holding) updateOverlay();
                    return;
                case DURATION:
                    if (showing) scheduleExpiration();
                    return;
                case LIVE_GLASS_LENS:
                    stopLiveOverlay();
                    return;
                case HOLD_ORIENTATION:
                    if (!preferences.getBoolean(HOLD_ORIENTATION, false)) cancelManualRotation();
                    refresh();
                    return;
                case VIBRATE: case START_AT_BOOT: case APP_THEME:
                    return;
            }
        }
        refresh();
    }

    private SharedPreferences preferences;
    private Context labels;
    private ForegroundAppTracker appTracker;
    private String foregroundPackage;
    private boolean foregroundGame;
    private WindowManager windows;
    private BubbleWindow overlay;
    private OrientationEventListener sensor;
    private RotationPreference rotationPreference;
    private Mode mode = Mode.BUBBLE;
    private int displayRotation;
    private int candidate = RotationCore.NONE;
    private int sensorDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
    private int suggestedDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
    private int manualRotation = RotationCore.NONE;
    private String heldPackage;
    private boolean holding;
    private int sensitivity = 1;
    private boolean showing;
    private boolean awaitingLensFrame;
    private boolean screenAvailable;
    private boolean autoRotate;
    private boolean naturalLandscape;
    private boolean portraitOnWake;
    private boolean retriedOverlay;
    private boolean restoringPermissions;

    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                main.removeCallbacks(refreshAfterUnlock);
                portraitOnWake = preferences.getBoolean(PORTRAIT_LOCK, false);
                screenAvailable = false;
                LensProjectionService.stop(RotationService.this);
                stopAppTracking();
                pauseSensor();
                rotationPreference.release();
            } else {
                onPermissionChanged();
                if (!screenAvailable && isRunning() && getSystemService(PowerManager.class).isInteractive()) {
                    // Some devices deliver the unlock broadcast before Keyguard reports the new state.
                    main.removeCallbacks(refreshAfterUnlock);
                    main.postDelayed(refreshAfterUnlock, UNLOCK_SETTLE_MS);
                }
            }
        }
    };

    static boolean isRunning() {
        return running.get() != null;
    }

    static boolean hasRequiredPermissions(Context context) {
        return Settings.canDrawOverlays(context) && Settings.System.canWrite(context);
    }

    static Intent resumeIntent(Context context) {
        return new Intent(context, RotationService.class).setAction(RESUME);
    }

    static void lensModeChanged() {
        RotationService service = running.get();
        if (service != null && !LensProjectionService.isActive()) {
            service.stopLiveOverlay();
            if (service.awaitingLensFrame) {
                service.finishLensFrame(null);
            } else if (service.overlay != null) {
                service.overlay.clearLensFrame();
                service.updateOverlay();
            }
        }
        notifyState();
    }

    private void stopLiveOverlay() {
        LensProjectionService.stopLive();
        if (overlay != null) overlay.stopLiveWindow();
    }

    static void observeState(Runnable listener) {
        stateListener = new WeakReference<>(listener);
    }

    static void stopObservingState(Runnable listener) {
        if (stateListener.get() == listener) stateListener.clear();
    }

    private static void notifyState() {
        Runnable listener = stateListener.get();
        if (listener != null) listener.run();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        preferences = RotationPreferences.open(this);
        labels = AppConfiguration.localized(this, preferences, false);
        appTracker = new ForegroundAppTracker(this, main, this::onForegroundAppChanged);
        AppOpsManager appOps = getSystemService(AppOpsManager.class);
        appOps.startWatchingMode(AppOpsManager.OPSTR_GET_USAGE_STATS, getPackageName(), permissionListener);
        appOps.startWatchingMode(AppOpsManager.OPSTR_WRITE_SETTINGS, getPackageName(), permissionListener);
        appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, getPackageName(), permissionListener);
        windows = getSystemService(WindowManager.class);
        getSystemService(DisplayManager.class).registerDisplayListener(this, main);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenEvents, filter);
        }
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, autoRotateObserver);
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        ensureNotificationChannel(labels);
        readDisplay();
        rotationPreference = new RotationPreference(() -> Settings.System.getInt(getContentResolver(),
                Settings.System.USER_ROTATION, displayRotation), this::writePreferredRotation);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            preferences.edit().putBoolean(ENABLED, false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!preferences.getBoolean(ENABLED, false)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean resuming = intent == null || RESUME.equals(intent.getAction());
        boolean hasPermissions = hasRequiredPermissions(this);
        restoringPermissions = resuming && !hasPermissions && running.get() != this;
        main.removeCallbacks(finishPermissionRestore);
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (IllegalStateException | SecurityException unavailable) {
            Log.i(LOG_TAG, "Android rejected foreground rotation monitoring", unavailable);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (restoringPermissions) {
            main.postDelayed(finishPermissionRestore, RESTORE_PERMISSION_WAIT_MS);
        } else if (hasPermissions) {
            activateMonitoring();
        } else {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void onPermissionChanged() {
        if (restoringPermissions) {
            if (hasRequiredPermissions(this)) finishPermissionRestore();
        } else {
            refresh();
        }
    }

    private void finishPermissionRestore() {
        if (!restoringPermissions) return;
        restoringPermissions = false;
        main.removeCallbacks(finishPermissionRestore);
        if (!preferences.getBoolean(ENABLED, false) || !hasRequiredPermissions(this)) {
            Log.i(LOG_TAG, "Rotation monitoring could not resume with the current permissions");
            stopSelf();
            return;
        }
        activateMonitoring();
        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
    }

    private void activateMonitoring() {
        running = new WeakReference<>(this);
        refresh();
        notifyState();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Log.d(LOG_TAG, "Recent task removed; the foreground rotation service stays started");
    }

    @Override
    public void onDestroy() {
        restoringPermissions = false;
        main.removeCallbacks(finishPermissionRestore);
        main.removeCallbacks(refreshAfterUnlock);
        if (running.get() == this) running.clear();
        LensProjectionService.stop(this);
        getSystemService(AppOpsManager.class).stopWatchingMode(permissionListener);
        stopAppTracking();
        notifyState();
        pauseSensor();
        rotationPreference.release();
        detachOverlay();
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        getContentResolver().unregisterContentObserver(autoRotateObserver);
        getSystemService(DisplayManager.class).unregisterDisplayListener(this);
        unregisterReceiver(screenEvents);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public void onDisplayAdded(int displayId) {}
    @Override public void onDisplayRemoved(int displayId) {}

    @Override
    public void onDisplayChanged(int displayId) {
        if (displayId != windows.getDefaultDisplay().getDisplayId()) return;
        int previousRotation = displayRotation;
        readDisplay();
        if (holding) {
            updateOverlay();
            return;
        }
        if (displayRotation != previousRotation) {
            boolean manual = manualRotation != RotationCore.NONE;
            main.removeCallbacks(settle);
            hideBubble();
            if (!manual) {
                retriedOverlay = false;
                queueCandidate(DISPLAY_SETTLE_MS);
            }
        } else if (showing) {
            updateOverlay();
        }
    }

    static void ensureNotificationChannel(Context context) {
        context.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL, context.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW));
    }

    private void readDisplay() {
        displayRotation = currentDisplayRotation();
        naturalLandscape = isNaturalLandscape(windows.getDefaultDisplay());
    }

    private int currentDisplayRotation() {
        return windows.getDefaultDisplay().getRotation();
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_rotation)
                .setContentTitle(labels.getString(R.string.app_name))
                .setContentText(labels.getString(restoringPermissions
                        ? R.string.service_enabling : R.string.notification_text))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true);
        if (preferences.getBoolean(NOTIFICATION_SHORTCUT, true)) {
            PendingIntent stop = PendingIntent.getService(this, 0,
                    new Intent(this, RotationService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(null, labels.getString(R.string.stop), stop).build());
        }
        return builder.build();
    }

    private void refresh() {
        if (running.get() != this || !preferences.getBoolean(ENABLED, false)) return;
        if (!hasRequiredPermissions(this)) {
            stopSelf();
            return;
        }
        screenAvailable = getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (!screenAvailable) {
            LensProjectionService.stop(this);
            stopAppTracking();
            pauseSensor();
            rotationPreference.release();
            return;
        }
        boolean nextAuto = isSystemAutoRotateOn();
        if (!nextAuto && (holding || preferences.getBoolean(RULES_ENABLED, false))
                && ForegroundAppTracker.canReadUsage(this)) {
            appTracker.start();
        } else {
            stopAppTracking();
            if (holding && heldPackage != null) {
                heldPackage = null;
                main.postDelayed(expireUntrackedHold, UNTRACKED_HOLD_MS);
            }
        }
        Mode nextMode = modeFor(preferences, foregroundPackage, foregroundGame);
        int nextSensitivity = preferences.getInt(SENSITIVITY, 1);
        if (mode != nextMode || autoRotate != nextAuto) {
            rotationPreference.release();
        }
        if (mode != nextMode || autoRotate != nextAuto || sensitivity != nextSensitivity) pauseSensor();
        mode = nextMode;
        autoRotate = nextAuto;
        sensitivity = nextSensitivity;

        if (autoRotate) {
            portraitOnWake = false;
            return;
        }
        switch (mode) {
            case PAUSE:
                pauseSensor();
                portraitOnWake = false;
                return;
            case PORTRAIT:
            case LANDSCAPE:
                pauseSensor();
                int target = mode == Mode.PORTRAIT ? portraitRotation() : landscapeRotation();
                rotationPreference.apply(target, true);
                portraitOnWake = false;
                return;
            case BUBBLE:
            case AUTO:
                if (portraitOnWake) {
                    rotationPreference.apply(portraitRotation(), false);
                    portraitOnWake = false;
                }
                startSensor();
        }
    }

    private void stopAppTracking() {
        appTracker.stop();
        foregroundPackage = null;
        foregroundGame = false;
    }

    private void onForegroundAppChanged(String packageName) {
        if (Objects.equals(foregroundPackage, packageName)) return;
        foregroundPackage = packageName;
        foregroundGame = false;
        if (packageName != null) {
            try {
                foregroundGame = isGame(getPackageManager().getApplicationInfo(packageName, 0));
            } catch (PackageManager.NameNotFoundException ignored) {
                // A package outside launcher visibility keeps the normal app default.
            }
        }
        if (holding && heldPackage == null && packageName != null) {
            heldPackage = packageName;
            main.removeCallbacks(expireUntrackedHold);
        } else if (!holding || !Objects.equals(heldPackage, packageName)) {
            cancelManualRotation();
        }
        hideBubble();
        refresh();
        if (mode == Mode.BUBBLE) {
            retriedOverlay = false;
            queueCandidate(STABLE_MS);
        }
    }

    private void startSensor() {
        if (sensor != null) return;
        sensor = new OrientationEventListener(this, SensorManager.SENSOR_DELAY_NORMAL) {
            @Override public void onOrientationChanged(int degrees) {
                if (sensor != this || !screenAvailable) return;
                sensorDegrees = degrees;
                int next = RotationCore.detectRotation(degrees, candidate, sensitivity);
                if (next == candidate) {
                    rearmAfterMovement(degrees);
                    return;
                }
                candidate = next;
                suggestedDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
                retriedOverlay = false;
                hideBubble();
                queueCandidate(STABLE_MS);
            }
        };
        if (sensor.canDetectOrientation()) {
            sensor.enable();
        } else {
            preferences.edit().putBoolean(ENABLED, false).apply();
            stopSelf();
        }
    }

    private void pauseSensor() {
        if (sensor != null) {
            sensor.disable();
            sensor = null;
        }
        candidate = RotationCore.NONE;
        sensorDegrees = suggestedDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
        main.removeCallbacks(settle);
        cancelManualRotation();
        hideBubble();
    }

    private void rearmAfterMovement(int degrees) {
        if (mode != Mode.BUBBLE || showing || manualRotation != RotationCore.NONE
                || candidate == RotationCore.NONE || candidate == displayRotation
                || suggestedDegrees == OrientationEventListener.ORIENTATION_UNKNOWN) return;
        int distance = Math.abs(degrees - suggestedDegrees);
        if (Math.min(distance, 360 - distance) >= REARM_DEGREES) {
            suggestedDegrees = degrees;
            retriedOverlay = false;
            queueCandidate(STABLE_MS);
        }
    }

    private void queueCandidate(long delay) {
        main.removeCallbacks(settle);
        if (sensor != null && candidate != RotationCore.NONE && manualRotation == RotationCore.NONE) {
            main.postDelayed(settle, delay);
        }
    }

    private void actOnCandidate() {
        if (candidate == RotationCore.NONE || !screenAvailable || manualRotation != RotationCore.NONE
                || isSystemAutoRotateOn()) return;
        if (mode == Mode.AUTO
                || (candidate == portraitRotation() && isLandscape(displayRotation)
                && preferences.getBoolean(PORTRAIT_AUTO, false))) {
            rotationPreference.apply(candidate, mode == Mode.AUTO);
        } else if (candidate != displayRotation) {
            suggestedDegrees = sensorDegrees;
            if (showing) {
                updateOverlay();
                scheduleExpiration();
                return;
            }
            showing = true;
            awaitingLensFrame = preferences.getInt(THEME, 0) == 1 && overlay == null
                    && LensProjectionService.capture(this::finishLensFrame);
            if (!awaitingLensFrame) finishLensFrame(null);
        }
    }

    private void finishLensFrame(LensFrame frame) {
        boolean captured = awaitingLensFrame;
        awaitingLensFrame = false;
        if (frame != null && (!showing || currentDisplayRotation() != frame.rotation
                || preferences.getInt(THEME, 0) != 1)) {
            frame.recycle();
            frame = null;
        }
        boolean canStartLive = captured && screenAvailable && LensProjectionService.wantsLive();
        updateOverlay(frame);
        if (canStartLive && showing && overlay != null) {
            BubbleWindow owner = overlay;
            owner.startLiveAfterLayout(region -> startLiveOverlay(owner, region));
        }
        if (showing) scheduleExpiration();
    }

    private void startLiveOverlay(BubbleWindow owner, Rect region) {
        if (!showing || overlay != owner || !LensProjectionService.wantsLive()) return;
        if (region == null || region.isEmpty() || !LensProjectionService.startLive(region, patch -> {
            if (overlay != owner || patch == null || !region.equals(owner.lensRegion())) {
                if (patch != null) patch.recycle();
                stopLiveOverlay();
                if (patch == null) LensProjectionService.useSnapshotFallback();
                return;
            }
            owner.setLivePatch(patch);
            LensProjectionService.liveFramePresented();
        })) {
            stopLiveOverlay();
            LensProjectionService.useSnapshotFallback();
        }
    }

    private boolean isLandscape(int rotation) {
        boolean quarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270;
        return naturalLandscape != quarterTurn;
    }

    private int portraitRotation() {
        return naturalLandscape ? Surface.ROTATION_90 : Surface.ROTATION_0;
    }

    private int landscapeRotation() {
        if (isLandscape(displayRotation)) return displayRotation;
        return naturalLandscape ? Surface.ROTATION_0 : Surface.ROTATION_90;
    }

    private boolean isSystemAutoRotateOn() {
        return Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) != 0;
    }

    private boolean writePreferredRotation(int rotation) {
        if (!Settings.System.canWrite(this)) return false;
        try {
            // Leave the active Activity's orientation request in control of fullscreen.
            return Settings.System.putInt(getContentResolver(), Settings.System.USER_ROTATION, rotation);
        } catch (SecurityException denied) {
            return false;
        }
    }

    private void onBubbleTapped() {
        if (holding) {
            cancelManualRotation();
            refresh();
            return;
        }
        if (!showing || candidate == RotationCore.NONE) return;
        if (isSystemAutoRotateOn()) {
            refresh();
            return;
        }
        int target = candidate;
        hideBubble();
        if (!rotationPreference.apply(target, false)) {
            Toast.makeText(this, labels.getString(R.string.rotation_write_failed), Toast.LENGTH_SHORT).show();
            return;
        }
        if (preferences.getBoolean(VIBRATE, false)) {
            getSystemService(Vibrator.class).vibrate(
                    VibrationEffect.createOneShot(24, VibrationEffect.DEFAULT_AMPLITUDE));
        }
        cancelManualRotation();
        manualRotation = target;
        main.postDelayed(tryWindowRotation, PREFERENCE_RESPONSE_MS);
    }

    private void tryWindowRotation() {
        if (manualRotation == RotationCore.NONE || !screenAvailable || isSystemAutoRotateOn()) {
            cancelManualRotation();
            return;
        }
        if (currentDisplayRotation() == manualRotation) {
            cancelManualRotation();
            return;
        }
        if (!preferences.getBoolean(HOLD_ORIENTATION, false)) {
            cancelManualRotation();
            Toast.makeText(this, labels.getString(R.string.app_controls_rotation), Toast.LENGTH_SHORT).show();
            return;
        }

        // The visible lock always offers a way back to the foreground app's orientation policy.
        holding = true;
        heldPackage = foregroundPackage;
        updateOverlay();
        if (holding) {
            refresh();
            if (holding) {
                if (heldPackage == null) main.postDelayed(expireUntrackedHold, UNTRACKED_HOLD_MS);
                main.postDelayed(checkManualRotation, HOLD_RESPONSE_MS);
                Toast.makeText(this, labels.getString(R.string.orientation_held), Toast.LENGTH_SHORT).show();
            }
        }
    }

    private int requestedOrientation(int rotation) {
        if (isLandscape(rotation)) {
            int primary = naturalLandscape ? Surface.ROTATION_0 : Surface.ROTATION_90;
            return rotation == primary ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    : ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE;
        }
        return rotation == portraitRotation() ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT;
    }

    private void checkManualRotation() {
        if (holding && currentDisplayRotation() != manualRotation) {
            cancelManualRotation();
            refresh();
            Toast.makeText(this, labels.getString(R.string.app_controls_rotation), Toast.LENGTH_SHORT).show();
        }
    }

    private void finishUntrackedHold() {
        if (holding && heldPackage == null) {
            cancelManualRotation();
            refresh();
        }
    }

    private void cancelManualRotation() {
        main.removeCallbacks(tryWindowRotation);
        main.removeCallbacks(checkManualRotation);
        main.removeCallbacks(expireUntrackedHold);
        if (holding) detachOverlay();
        holding = false;
        heldPackage = null;
        manualRotation = RotationCore.NONE;
    }

    private void hideBubble() {
        main.removeCallbacks(expire);
        if (showing) {
            showing = false;
            updateOverlay();
        }
    }

    private void scheduleExpiration() {
        main.removeCallbacks(expire);
        int duration = preferences.getInt(DURATION, 5);
        if (duration > 0) main.postDelayed(expire, duration * 1000L);
    }

    private void updateOverlay() {
        updateOverlay(null);
    }

    private void updateOverlay(LensFrame frame) {
        if (!screenAvailable || (!showing && !holding)) {
            detachOverlay();
            if (frame != null) frame.recycle();
            return;
        }
        if (awaitingLensFrame) return;
        try {
            if (overlay == null) {
                Context context = this;
                if (Build.VERSION.SDK_INT >= 30) {
                    context = createDisplayContext(windows.getDefaultDisplay())
                            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
                }
                overlay = new BubbleWindow(context, this::onBubbleTapped);
            }
            WindowManager.LayoutParams params = overlay.parameters();
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            if (preferences.getBoolean(BEHIND_KEYBOARD, true)) {
                params.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            } else {
                params.flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            }
            params.screenOrientation = holding ? requestedOrientation(manualRotation)
                    : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            params.width = params.height = Math.round(preferences.getInt(SIZE, 52)
                    * getResources().getDisplayMetrics().density);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.x = params.y = 0;
            placeBubble(params);
            if (frame != null) {
                overlay.setLensFrame(frame);
                frame = null;
            }
            overlay.update(preferences, params, holding ? manualRotation : candidate, displayRotation, holding);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException exception) {
            boolean wasHolding = holding;
            showing = false;
            main.removeCallbacks(expire);
            detachOverlay();
            if (wasHolding) {
                cancelManualRotation();
                Toast.makeText(this, labels.getString(R.string.app_controls_rotation), Toast.LENGTH_SHORT).show();
            }
            if (!Settings.canDrawOverlays(this)) {
                refresh();
            } else if (!wasHolding && !retriedOverlay) {
                retriedOverlay = true;
                queueCandidate(DISPLAY_SETTLE_MS);
            }
        } finally {
            if (frame != null) frame.recycle();
        }
    }

    private void placeBubble(WindowManager.LayoutParams params) {
        int margin = Math.round(BUBBLE_EDGE_DP * getResources().getDisplayMetrics().density);
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            params.setFitInsetsIgnoringVisibility(true);
        }
        if (usesAdaptivePosition(preferences)) {
            int upright = portraitRotation();
            if (holding || candidate == RotationCore.NONE) {
                params.gravity = adaptiveGravity(preferences, holding ? manualRotation : displayRotation, upright);
            } else {
                params.gravity = adaptiveTransitionGravity(preferences, displayRotation, candidate, upright);
            }
            params.x = margin;
            params.y = margin;
            return;
        }
        PointF relative = positionFor(preferences, displayRotation);
        int width;
        int height;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = windows.getCurrentWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            width = bounds.width() - insets.left - insets.right;
            height = bounds.height() - insets.top - insets.bottom;
        } else {
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            windows.getDefaultDisplay().getMetrics(metrics);
            width = metrics.widthPixels;
            height = metrics.heightPixels;
        }
        params.x = margin + Math.round(Math.max(0, width - params.width - 2 * margin) * relative.x);
        params.y = margin + Math.round(Math.max(0, height - params.height - 2 * margin) * relative.y);
    }

    private void detachOverlay() {
        stopLiveOverlay();
        if (awaitingLensFrame) {
            awaitingLensFrame = false;
            LensProjectionService.cancelCapture();
        }
        if (overlay != null) overlay.dismiss();
        overlay = null;
    }
}
