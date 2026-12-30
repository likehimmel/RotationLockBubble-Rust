package io.github.likehimmel.rotationbubble;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.PixelFormat;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

public final class RotationService extends Service {
    private static final String CHANNEL = "manual_rotation";
    private static final String STOP = "io.github.likehimmel.rotationbubble.STOP";
    private static final int NOTIFICATION_ID = 1;
    private static final long STABLE_MS = 200;
    private static final long SUGGESTION_MS = 5_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reveal = this::showBubble;
    private final Runnable expire = this::hideBubble;
    private OrientationEventListener orientationListener;
    private WindowManager windows;
    private Button bubble;
    private int candidate = RotationCore.NONE;
    private int lockedRotation;
    private boolean active;
    private boolean autoRotate;

    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                stopListening();
            } else {
                refreshSettings();
            }
        }
    };

    private final ContentObserver rotationSettings = new ContentObserver(main) {
        @Override
        public void onChange(boolean selfChange) {
            refreshSettings();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        windows = getSystemService(WindowManager.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenEvents, filter);
        }
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, rotationSettings);
        getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.USER_ROTATION), false, rotationSettings);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        autoRotate = isAutoRotateOn();
        startForeground(NOTIFICATION_ID, buildNotification());
        active = true;
        refreshSettings();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        active = false;
        stopListening();
        getContentResolver().unregisterContentObserver(rotationSettings);
        unregisterReceiver(screenEvents);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, RotationService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_rotation)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(autoRotate ? R.string.notification_paused : R.string.notification_text))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
    }

    private boolean isAutoRotateOn() {
        return Settings.System.getInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0) != 0;
    }

    private void refreshSettings() {
        if (!active) {
            return;
        }
        if (!Settings.canDrawOverlays(this) || !Settings.System.canWrite(this)) {
            stopListening();
            stopSelf();
            return;
        }
        boolean newAutoRotate = isAutoRotateOn();
        if (autoRotate != newAutoRotate) {
            autoRotate = newAutoRotate;
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
        }
        lockedRotation = Settings.System.getInt(getContentResolver(), Settings.System.USER_ROTATION,
                windows.getDefaultDisplay().getRotation());
        if (candidate == lockedRotation) {
            main.removeCallbacks(reveal);
            hideBubble();
        }
        boolean interactive = getSystemService(PowerManager.class).isInteractive();
        boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (autoRotate || !interactive || locked) {
            stopListening();
        } else if (orientationListener == null) {
            orientationListener = new OrientationEventListener(this, SensorManager.SENSOR_DELAY_NORMAL) {
                @Override
                public void onOrientationChanged(int degrees) {
                    if (orientationListener == this) {
                        updateCandidate(degrees);
                    }
                }
            };
            if (!orientationListener.canDetectOrientation()) {
                stopSelf();
                return;
            }
            orientationListener.enable();
        }
    }

    private void stopListening() {
        if (orientationListener != null) {
            orientationListener.disable();
            orientationListener = null;
        }
        candidate = RotationCore.NONE;
        main.removeCallbacks(reveal);
        hideBubble();
    }

    private void updateCandidate(int degrees) {
        int next = RotationCore.detectRotation(degrees, candidate);
        if (next == candidate) {
            return;
        }
        candidate = next;
        main.removeCallbacks(reveal);
        hideBubble();
        if (candidate != RotationCore.NONE && candidate != lockedRotation) {
            main.postDelayed(reveal, STABLE_MS);
        }
    }

    private void showBubble() {
        if (orientationListener == null || candidate == RotationCore.NONE || candidate == lockedRotation) {
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        Button button = new Button(this);
        button.setText(R.string.rotate);
        button.setOnClickListener(view -> applyRotation());
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.BOTTOM | Gravity.END;
        int margin = (int) (16 * getResources().getDisplayMetrics().density);
        params.x = margin;
        params.y = margin;
        try {
            windows.addView(button, params);
            bubble = button;
            main.postDelayed(expire, SUGGESTION_MS);
        } catch (WindowManager.BadTokenException | SecurityException exception) {
            stopSelf();
        }
    }

    private void applyRotation() {
        if (orientationListener == null || candidate == RotationCore.NONE || isAutoRotateOn()) {
            refreshSettings();
            hideBubble();
            return;
        }
        try {
            if (Settings.System.putInt(getContentResolver(), Settings.System.USER_ROTATION, candidate)) {
                lockedRotation = candidate;
            } else {
                Toast.makeText(this, R.string.rotation_failed, Toast.LENGTH_SHORT).show();
            }
        } catch (SecurityException exception) {
            Toast.makeText(this, R.string.rotation_failed, Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        hideBubble();
    }

    private void hideBubble() {
        main.removeCallbacks(expire);
        if (bubble != null) {
            windows.removeViewImmediate(bubble);
            bubble = null;
        }
    }
}
