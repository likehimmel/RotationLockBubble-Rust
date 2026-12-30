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
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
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
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.function.Consumer;

public final class LensProjectionService extends Service {
    private static final String CHANNEL = "glass_screen_share";
    private static final String CONSENT = "screen_consent";
    private static final String STOP = "stop_lens_projection";
    private static final int NOTIFICATION = 2;
    private static final int MAX_CAPTURE_EDGE = 960;
    private static final long FRAME_TIMEOUT_MS = 600;
    private static final long LIVE_START_TIMEOUT_MS = 900;
    private static final long LIVE_FRAME_INTERVAL_MS = 100;
    private static LensProjectionService active;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::captureTimedOut;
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
            if (!visible) captureTimedOut();
        }
    };
    private MediaProjection projection;
    private VirtualDisplay mirror;
    private ImageReader reader;
    private Consumer<LensFrame> pending;
    private Consumer<Bitmap> liveFrames;
    private Rect liveRegion;
    private long nextLiveFrame;
    private boolean deliveredLiveFrame;
    private int unusableLiveFrames;
    private boolean liveFallback;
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

    static boolean wantsLive() {
        return active != null
                && RotationPreferences.open(active).getBoolean(RotationPreferences.LIVE_GLASS_LENS, false);
    }

    static boolean isLiveFallback() {
        return active != null && active.liveFallback;
    }

    static boolean startLive(Rect region, Consumer<Bitmap> frames) {
        if (!wantsLive() || active.reader != null) return false;
        active.liveFrames = frames;
        active.liveRegion = new Rect(region);
        active.nextLiveFrame = 0;
        active.deliveredLiveFrame = false;
        active.unusableLiveFrames = 0;
        return active.attachCaptureSurface();
    }

    static void stopLive() {
        if (active != null && active.liveFrames != null) active.discardRequest();
    }

    static void retryLive() {
        if (active != null) active.liveFallback = false;
    }

    static void liveFramePresented() {
        if (active != null && active.liveFallback) {
            active.liveFallback = false;
            RotationService.lensModeChanged();
        }
    }

    static void useSnapshotFallback() {
        if (active == null) return;
        stopLive();
        if (active.liveFallback) return;
        active.liveFallback = true;
        Context labels = AppConfiguration.localized(active, RotationPreferences.open(active), false);
        Toast.makeText(active, labels.getString(R.string.lens_live_fallback), Toast.LENGTH_LONG).show();
        RotationService.lensModeChanged();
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
        if (reader != null) return false;
        pending = result;
        return attachCaptureSurface();
    }

    @SuppressWarnings("deprecation")
    private boolean attachCaptureSurface() {
        if (projection == null || !captureVisible) {
            discardRequest();
            return false;
        }
        Display display = getSystemService(WindowManager.class).getDefaultDisplay();
        Point screen = new Point();
        display.getRealSize(screen);
        int rotation = display.getRotation();
        if (screen.x <= 0 || screen.y <= 0) {
            discardRequest();
            return false;
        }
        float scale = Math.min(1f, MAX_CAPTURE_EDGE / (float) Math.max(screen.x, screen.y));
        int width = Math.max(1, Math.round(screen.x * scale));
        int height = Math.max(1, Math.round(screen.y * scale));
        int density = Math.max(1, Math.round(getResources().getDisplayMetrics().densityDpi * scale));
        try {
            int[][] insets = captureInsets(display);
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(source -> onFrame(source, screen.x, screen.y, rotation, insets), main);
            if (mirror == null) {
                mirror = projection.createVirtualDisplay("Rotation lens", width, height, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.getSurface(), null, main);
                if (mirror == null) throw new IllegalStateException("Display creation unavailable");
            } else {
                mirror.resize(width, height, density);
                mirror.setSurface(reader.getSurface());
            }
            main.postDelayed(timeout, liveFrames == null ? FRAME_TIMEOUT_MS : LIVE_START_TIMEOUT_MS);
            return true;
        } catch (RuntimeException unavailable) {
            Log.w("RotationLens", "Could not attach capture surface", unavailable);
            discardRequest();
            main.post(this::stopSharing);
            return false;
        }
    }

    private int[][] captureInsets(Display display) {
        if (Build.VERSION.SDK_INT < 30) return new int[0][];
        Context displayContext = createDisplayContext(display);
        Context overlay = displayContext.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        WindowInsets insets = overlay.getSystemService(WindowManager.class).getCurrentWindowMetrics().getWindowInsets();
        int status = WindowInsets.Type.statusBars();
        int nav = WindowInsets.Type.navigationBars();
        int cutout = WindowInsets.Type.displayCutout();
        int[] types = {status | nav | cutout, status | nav, status | cutout, nav | cutout, status, nav, cutout};
        int[][] candidates = new int[types.length * 2][];
        for (int i = 0; i < types.length; i++) {
            Insets visible = insets.getInsets(types[i]);
            Insets stable = insets.getInsetsIgnoringVisibility(types[i]);
            candidates[i] = new int[]{visible.left, visible.top, visible.right, visible.bottom};
            candidates[i + types.length] = new int[]{stable.left, stable.top, stable.right, stable.bottom};
        }
        return candidates;
    }

    private void onFrame(ImageReader source, int screenWidth, int screenHeight, int rotation, int[][] insets) {
        if (source != reader) return;
        boolean waitingForAppSize = Build.VERSION.SDK_INT >= 34 && wantsLive()
                && (captureWidth <= 0 || captureHeight <= 0);
        LensCaptureGeometry geometry = waitingForAppSize ? null
                : LensCaptureGeometry.resolve(screenWidth, screenHeight, captureWidth, captureHeight, insets);
        if (liveFrames != null) {
            deliverLiveFrame(source, geometry);
            return;
        }
        if (pending == null) return;
        LensFrame frame = null;
        try (Image image = source.acquireLatestImage()) {
            if (image == null) return;
            if (geometry != null) {
                frame = LensFrame.fromImage(image, geometry, rotation);
            }
        } catch (RuntimeException unavailable) {
            Log.w("RotationLens", "Could not read capture buffer", unavailable);
        }
        if (frame != null) finishFrame(frame);
    }

    private void deliverLiveFrame(ImageReader source, LensCaptureGeometry geometry) {
        Bitmap patch = null;
        try (Image image = source.acquireLatestImage()) {
            long now = SystemClock.elapsedRealtime();
            if (image == null || now < nextLiveFrame) return;
            nextLiveFrame = now + LIVE_FRAME_INTERVAL_MS;
            if (geometry != null) {
                Rect region = liveRegion;
                patch = LensFrame.cropImage(image, geometry, region.left, region.top,
                        region.width(), region.height());
            }
        } catch (RuntimeException unavailable) {
            Log.w("RotationLens", "Could not read live lens crop", unavailable);
        }
        if (patch == null) {
            if (deliveredLiveFrame && ++unusableLiveFrames >= 3) captureTimedOut();
            return;
        }
        deliveredLiveFrame = true;
        unusableLiveFrames = 0;
        main.removeCallbacks(timeout);
        liveFrames.accept(patch);
    }

    private void captureTimedOut() {
        if (liveFrames == null) {
            finishFrame(null);
        } else {
            Consumer<Bitmap> frames = liveFrames;
            discardRequest();
            frames.accept(null);
        }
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
        liveFrames = null;
        liveRegion = null;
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
