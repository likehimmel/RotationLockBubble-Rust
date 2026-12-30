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
import android.graphics.Point;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.Insets;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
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
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.Objects;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

public final class RotationService extends Service implements DisplayManager.DisplayListener {
    static final String CHANNEL = "manual_rotation";
    private static final String STOP = "io.github.likehimmel.rotationbubble.STOP";
    private static final int NOTIFICATION_ID = 1;
    private static final long STABLE_MS = 180;
    private static final long DISPLAY_SETTLE_MS = 320;
    private static final long PREFERENCE_RESPONSE_MS = 500;
    private static final long MAX_WINDOW_REQUEST_MS = 1100;
    private static final long WINDOW_SETTLE_MS = 220;
    private static final int REARM_DEGREES = 14;
    private static WeakReference<RotationService> running = new WeakReference<>(null);
    private static WeakReference<Runnable> stateListener = new WeakReference<>(null);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable settle = this::actOnCandidate;
    private final Runnable expire = this::hideBubble;
    private final Runnable tryWindowRotation = this::tryWindowRotation;
    private final Runnable releaseWindowRotation = this::releaseWindowRotation;
    private final Runnable checkManualRotation = this::checkManualRotation;
    private final ContentObserver autoRotateObserver = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) {
            refresh();
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener = this::onPreferenceChanged;
    private final AppOpsManager.OnOpChangedListener permissionListener = (op, pkg) -> main.post(this::refresh);

    private void onPreferenceChanged(SharedPreferences store, String key) {
        if (NOTIFICATION_SHORTCUT.equals(key) && running.get() == this) {
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
            return;
        }
        if (key != null) {
            switch (key) {
                case BACKGROUND: case FOREGROUND: case ICON: case THEME: case SIZE: case POSITION:
                case POSITION_X: case POSITION_Y: case BEHIND_KEYBOARD:
                    if (showing) updateOverlay();
                    return;
                case DURATION:
                    if (showing) scheduleExpiration();
                    return;
                case VIBRATE: case START_AT_BOOT:
                    return;
            }
        }
        refresh();
    }

    private SharedPreferences preferences;
    private ForegroundAppTracker appTracker;
    private String foregroundPackage;
    private boolean foregroundGame;
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    private FrameLayout overlay;
    private BubbleIcon icon;
    private View orientationWindow;
    private OrientationEventListener sensor;
    private RotationPreference rotationPreference;
    private Mode mode = Mode.BUBBLE;
    private int displayRotation;
    private int candidate = RotationCore.NONE;
    private int sensorDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
    private int suggestedDegrees = OrientationEventListener.ORIENTATION_UNKNOWN;
    private int manualRotation = RotationCore.NONE;
    private int sensitivity = 1;
    private boolean showing;
    private boolean screenAvailable;
    private boolean autoRotate;
    private boolean naturalLandscape;
    private boolean portraitOnWake;
    private boolean retriedOverlay;

    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                portraitOnWake = preferences.getBoolean(PORTRAIT_LOCK, false);
                screenAvailable = false;
                stopAppTracking();
                pauseSensor();
                rotationPreference.release();
            } else {
                refresh();
            }
        }
    };

    static boolean isRunning() {
        return running.get() != null;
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
        appTracker = new ForegroundAppTracker(this, main, this::onForegroundAppChanged);
        AppOpsManager appOps = getSystemService(AppOpsManager.class);
        appOps.startWatchingMode(AppOpsManager.OPSTR_GET_USAGE_STATS, getPackageName(), permissionListener);
        appOps.startWatchingMode(AppOpsManager.OPSTR_WRITE_SETTINGS, getPackageName(), permissionListener);
        windows = getSystemService(WindowManager.class);
        getSystemService(DisplayManager.class).registerDisplayListener(this, main);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenEvents, filter);
        }
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, autoRotateObserver);
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        ensureNotificationChannel(this);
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
        if (intent == null && !preferences.getBoolean(ENABLED, false)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification());
        running = new WeakReference<>(this);
        preferences.edit().putBoolean(ENABLED, true).apply();
        notifyState();
        refresh();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        if (running.get() == this) running.clear();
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
        if (displayRotation != previousRotation) {
            boolean manual = manualRotation != RotationCore.NONE;
            if (manual && displayRotation == manualRotation) {
                main.removeCallbacks(tryWindowRotation);
                if (orientationWindow == null) {
                    cancelManualRotation();
                } else {
                    main.removeCallbacks(releaseWindowRotation);
                    main.postDelayed(releaseWindowRotation, WINDOW_SETTLE_MS);
                }
            }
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
        Point dimensions = new Point();
        windows.getDefaultDisplay().getRealSize(dimensions);
        boolean currentLandscape = dimensions.x > dimensions.y;
        boolean quarterTurn = displayRotation == Surface.ROTATION_90 || displayRotation == Surface.ROTATION_270;
        naturalLandscape = currentLandscape != quarterTurn;
    }

    private int currentDisplayRotation() {
        return windows.getDefaultDisplay().getRotation();
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_rotation)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notification_text))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true);
        if (preferences.getBoolean(NOTIFICATION_SHORTCUT, true)) {
            PendingIntent stop = PendingIntent.getService(this, 0,
                    new Intent(this, RotationService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build());
        }
        return builder.build();
    }

    private void refresh() {
        if (running.get() != this || !preferences.getBoolean(ENABLED, false)) return;
        if (!Settings.canDrawOverlays(this) || !Settings.System.canWrite(this)) {
            preferences.edit().putBoolean(ENABLED, false).apply();
            stopSelf();
            return;
        }
        screenAvailable = getSystemService(PowerManager.class).isInteractive()
                && !getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (!screenAvailable) {
            stopAppTracking();
            pauseSensor();
            rotationPreference.release();
            return;
        }
        boolean nextAuto = isSystemAutoRotateOn();
        if (!nextAuto && preferences.getBoolean(RULES_ENABLED, false)
                && ForegroundAppTracker.canReadUsage(this)) {
            appTracker.start();
        } else {
            stopAppTracking();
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
        cancelManualRotation();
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
            showing = true;
            updateOverlay();
            if (showing) scheduleExpiration();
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
        if (!showing || candidate == RotationCore.NONE) return;
        if (isSystemAutoRotateOn()) {
            refresh();
            return;
        }
        int target = candidate;
        hideBubble();
        if (!rotationPreference.apply(target, false)) {
            Toast.makeText(this, R.string.rotation_write_failed, Toast.LENGTH_SHORT).show();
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

        // Try a single short request after a tap, then yield back to the foreground Activity.
        View anchor = new View(this);
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        layout.alpha = 0.05f;
        layout.gravity = Gravity.TOP | Gravity.START;
        layout.screenOrientation = requestedOrientation(manualRotation);
        try {
            windows.addView(anchor, layout);
            orientationWindow = anchor;
            main.postDelayed(releaseWindowRotation, MAX_WINDOW_REQUEST_MS);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException ignored) {
            checkManualRotation();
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

    private void releaseWindowRotation() {
        removeWindow(orientationWindow);
        orientationWindow = null;
        main.postDelayed(checkManualRotation, DISPLAY_SETTLE_MS);
    }

    private void checkManualRotation() {
        boolean rejected = manualRotation != RotationCore.NONE && screenAvailable
                && currentDisplayRotation() != manualRotation;
        cancelManualRotation();
        if (rejected) Toast.makeText(this, R.string.app_controls_rotation, Toast.LENGTH_SHORT).show();
    }

    private void cancelManualRotation() {
        main.removeCallbacks(tryWindowRotation);
        main.removeCallbacks(releaseWindowRotation);
        main.removeCallbacks(checkManualRotation);
        removeWindow(orientationWindow);
        orientationWindow = null;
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
        if (!screenAvailable || !showing) {
            detachOverlay();
            return;
        }
        try {
            boolean attached = overlay != null;
            if (!attached) {
                overlay = new FrameLayout(this);
                icon = new BubbleIcon(this);
                icon.setOnClickListener(view -> onBubbleTapped());
                overlay.addView(icon, new FrameLayout.LayoutParams(-1, -1));
                params = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                params.format = PixelFormat.TRANSLUCENT;
            }
            icon.appearance(preferences, candidate, displayRotation);
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            if (preferences.getBoolean(BEHIND_KEYBOARD, true)) {
                params.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            }
            params.width = params.height = Math.round(preferences.getInt(SIZE, 52)
                    * getResources().getDisplayMetrics().density);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.x = params.y = 0;
            placeBubble();
            if (attached) windows.updateViewLayout(overlay, params);
            else windows.addView(overlay, params);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException | SecurityException exception) {
            showing = false;
            main.removeCallbacks(expire);
            detachOverlay();
            if (!Settings.canDrawOverlays(this)) {
                refresh();
            } else if (!retriedOverlay) {
                retriedOverlay = true;
                queueCandidate(DISPLAY_SETTLE_MS);
            }
        }
    }

    private void placeBubble() {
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
        int margin = Math.round(12 * getResources().getDisplayMetrics().density);
        params.x = margin + Math.round(Math.max(0, width - params.width - 2 * margin) * relative.x);
        params.y = margin + Math.round(Math.max(0, height - params.height - 2 * margin) * relative.y);
    }

    private void detachOverlay() {
        removeWindow(overlay);
        overlay = null;
        icon = null;
    }

    private void removeWindow(View window) {
        if (window == null || window.getParent() == null) return;
        try {
            windows.removeViewImmediate(window);
        } catch (IllegalArgumentException exception) {
            android.util.Log.d("RotationBubble", "Overlay already detached", exception);
        }
    }
}
