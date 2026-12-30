package io.github.likehimmel.rotationbubble;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.function.Consumer;

public final class LensProjectionService extends Service {
    private static final String CHANNEL = "glass_screen_share";
    private static final String CONSENT = "screen_consent";
    private static final String STOP = "stop_lens_projection";
    private static final int NOTIFICATION = 2;
    private static final int MAX_CAPTURE_EDGE = 960;
    private static final long FRAME_TIMEOUT_MS = 450;
    private static LensProjectionService active;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishFrame(null);
    private final MediaProjection.Callback projectionEvents = new MediaProjection.Callback() {
        @Override public void onStop() {
            stopSharing();
        }

        @Override public void onCapturedContentResize(int width, int height) {
            captureWidth = width;
            captureHeight = height;
        }

        @Override public void onCapturedContentVisibilityChanged(boolean visible) {
            captureVisible = visible;
            if (!visible) finishFrame(null);
        }
    };
    private MediaProjection projection;
    private VirtualDisplay mirror;
    private ImageReader reader;
    private Consumer<LensFrame> pending;
    private int captureWidth;
    private int captureHeight;
    private boolean captureVisible = true;

    static Intent intent(Context context, Intent permission) {
        return new Intent(context, LensProjectionService.class).putExtra(CONSENT, permission);
    }

    static boolean isActive() {
        return active != null;
    }

    static boolean capture(Consumer<LensFrame> result) {
        return active != null && active.requestFrame(result);
    }

    static void cancelCapture() {
        if (active != null) active.discardRequest();
    }

    static void stop(Context context) {
        if (active != null) active.stopSharing();
        else context.stopService(new Intent(context, LensProjectionService.class));
    }

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction()) || !RotationService.isRunning()
                || RotationPreferences.open(this).getInt(RotationPreferences.THEME, 0) != 1) {
            stopSharing();
            return START_NOT_STICKY;
        }
        if (active == this) return START_NOT_STICKY;
        Intent consent = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(CONSENT, Intent.class)
                : intent.getParcelableExtra(CONSENT);
        if (consent == null) {
            stopSharing();
            return START_NOT_STICKY;
        }

        Context labels = AppConfiguration.localized(this, RotationPreferences.open(this), false);
        try {
            Notification notification = notification(labels);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIFICATION, notification);
            }
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, consent);
            if (projection == null) throw new IllegalStateException("Screen sharing unavailable");
            projection.registerCallback(projectionEvents, main);
            active = this;
            RotationService.lensModeChanged();
        } catch (IllegalStateException | SecurityException denied) {
            Log.w("RotationLens", "Screen sharing unavailable", denied);
            Toast.makeText(this, labels.getString(R.string.lens_share_unavailable), Toast.LENGTH_LONG).show();
            stopSharing();
        }
        return START_NOT_STICKY;
    }

    private Notification notification(Context labels) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                labels.getString(R.string.lens_share_title), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, NOTIFICATION, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, NOTIFICATION,
                new Intent(this, LensProjectionService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_rotation)
                .setContentTitle(labels.getString(R.string.lens_share_title))
                .setContentText(labels.getString(R.string.lens_share_notification))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, labels.getString(R.string.lens_share_stop), stop).build())
                .build();
    }

    @SuppressWarnings("deprecation")
    private boolean requestFrame(Consumer<LensFrame> result) {
        if (projection == null || pending != null || !captureVisible) return false;
        Display display = getSystemService(WindowManager.class).getDefaultDisplay();
        Point screen = new Point();
        display.getRealSize(screen);
        int rotation = display.getRotation();
        if (screen.x <= 0 || screen.y <= 0) return false;
        float scale = Math.min(1f, MAX_CAPTURE_EDGE / (float) Math.max(screen.x, screen.y));
        int width = Math.max(1, Math.round(screen.x * scale));
        int height = Math.max(1, Math.round(screen.y * scale));
        int density = Math.max(1, Math.round(getResources().getDisplayMetrics().densityDpi * scale));
        try {
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(source -> onFrame(source, screen.x, screen.y, rotation), main);
            pending = result;
            if (mirror == null) {
                mirror = projection.createVirtualDisplay("Rotation lens", width, height, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.getSurface(), null, main);
                if (mirror == null) throw new IllegalStateException("Display creation unavailable");
            } else {
                mirror.resize(width, height, density);
                mirror.setSurface(reader.getSurface());
            }
            main.postDelayed(timeout, FRAME_TIMEOUT_MS);
            return true;
        } catch (RuntimeException unavailable) {
            Log.w("RotationLens", "Could not attach capture surface", unavailable);
            discardRequest();
            main.post(this::stopSharing);
            return false;
        }
    }

    private void onFrame(ImageReader source, int screenWidth, int screenHeight, int rotation) {
        if (source != reader || pending == null) return;
        LensFrame frame = null;
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            // An app-only share with different bounds cannot be mapped to physical screen coordinates.
            if (captureWidth <= 0 || captureHeight <= 0
                    || (Math.abs(captureWidth - screenWidth) <= 2 && Math.abs(captureHeight - screenHeight) <= 2)) {
                frame = LensFrame.fromImage(image, screenWidth, screenHeight, rotation);
            }
        } catch (RuntimeException unavailable) {
            Log.w("RotationLens", "Could not read capture buffer", unavailable);
        }
        finishFrame(frame);
    }

    private void finishFrame(LensFrame frame) {
        Consumer<LensFrame> result = pending;
        discardRequest();
        if (result != null) result.accept(frame);
        else if (frame != null) frame.recycle();
    }

    private void discardRequest() {
        main.removeCallbacks(timeout);
        pending = null;
        if (reader == null) return;
        if (mirror != null) {
            try {
                mirror.setSurface(null);
            } catch (RuntimeException released) {
                Log.w("RotationLens", "Projection surface already unavailable", released);
            }
        }
        reader.close();
        reader = null;
    }

    private void stopSharing() {
        releaseSharing();
        stopSelf();
    }

    private void releaseSharing() {
        boolean wasActive = active == this;
        if (wasActive) active = null;
        discardRequest();
        if (mirror != null) {
            mirror.release();
            mirror = null;
        }
        if (projection != null) {
            projection.unregisterCallback(projectionEvents);
            projection.stop();
            projection = null;
        }
        if (wasActive) RotationService.lensModeChanged();
    }

    @Override public void onDestroy() {
        releaseSharing();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
