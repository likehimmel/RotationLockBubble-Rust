package io.github.likehimmel.rotationbubble;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

public final class MainActivity extends Activity {
    private static final int NOTIFICATIONS = 1;
    private static final int INSTALL_PERMISSION = 2;
    private static final int EXPORT_SETTINGS = 3;
    private static final int IMPORT_SETTINGS = 4;
    private static final long AUTO_UPDATE_INTERVAL_MS = 15 * 60_000;
    private static long lastAutoCheck = -AUTO_UPDATE_INTERVAL_MS;
    private static final int WAITING_FOR_OVERLAY = 1;
    private static final int WAITING_FOR_ROTATION_SETTINGS = 2;
    private static final int[] PALETTE = {0xff5450a5, 0xfff9f6ff, 0xff211d3b, 0xff147a74, 0xffbc5244, 0xffffca66};

    private SharedPreferences preferences;
    private int ink;
    private int muted;
    private int accent;
    private int stroke;
    private FrameLayout root;
    private LinearLayout content;
    private TextView serviceStatus;
    private TextView permissionLink;
    private TextView rotationPermissionLink;
    private Switch serviceSwitch;
    private Switch notificationVisibility;
    private BubbleIcon sample;
    private BubbleWindow floatingPreview;
    private boolean syncingSwitch;
    private boolean holdingPreview;
    private boolean resumed;
    private boolean backupBusy;
    private boolean checkingUpdate;
    private boolean manualUpdateRequested;
    private boolean pendingManualUpdate;
    private GitHubUpdates.Release pendingUpdate;
    private GitHubUpdates.Release waitingToDownload;
    private AtomicBoolean cancelDownload;
    private int preparedInstall = -1;
    private int pendingServicePermission;
    private final Runnable clearPreview = this::removePreview;
    private final Runnable syncCallback = this::syncServiceStatus;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (store, key) -> {
        if (ENABLED.equals(key)) syncServiceStatus();
        refreshPreview();
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(AppConfiguration.configuration(RotationPreferences.open(base), true));
    }

    @Override
    protected void onCreate(Bundle state) {
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? R.style.RotationDarkTheme : R.style.RotationTheme);
        super.onCreate(state);
        ink = getColor(R.color.ink);
        muted = getColor(R.color.muted);
        accent = getColor(R.color.accent);
        stroke = getColor(R.color.stroke);
        preferences = RotationPreferences.open(this);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        pendingServicePermission = state == null ? 0 : state.getInt("pendingServicePermission");
        Bundle waiting = state == null ? null : state.getBundle("waitingToDownload");
        if (waiting != null) {
            waitingToDownload = new GitHubUpdates.Release(waiting.getString("tag"), "", waiting.getString("url"),
                    waiting.getString("digest"), waiting.getLong("size"));
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.page));
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.settings_scroll);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        content = column();
        content.setPadding(dp(22), dp(22), dp(22), dp(30));
        scroll.addView(content);
        root.addView(scroll);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                // Query the attached view. Some Android builds dereference a missing decor during Activity.onCreate().
                WindowInsetsController controller = view.getWindowInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    int appearance = dark ? 0 : mask;
                    if ((controller.getSystemBarsAppearance() & mask) != appearance) {
                        controller.setSystemBarsAppearance(appearance, mask);
                    }
                }
            }
            return insets;
        });
        setContentView(root);

        TextView title = text(getString(R.string.rotation_control), 34, ink, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        add(content, title, 0);
        addServiceControls();
        addPreview();
        addAppearance();
        addAppAppearance();
        addBehavior();
        addAppRules();
        addServiceOptions();
        addSettingsBackup();
        LinearLayout updates = section(getString(R.string.updates));
        TextView update = row(updates, getString(R.string.check_update), getString(R.string.version_current, BuildConfig.VERSION_NAME));
        ((View) update.getParent().getParent()).setOnClickListener(view -> showUpdateSettings());
    }

    @Override
    protected void onStart() {
        super.onStart();
        preferences.registerOnSharedPreferenceChangeListener(changes);
        RotationService.observeState(syncCallback);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        boolean allowed = Settings.canDrawOverlays(this);
        boolean canWrite = Settings.System.canWrite(this);
        permissionLink.setVisibility(allowed ? View.GONE : View.VISIBLE);
        rotationPermissionLink.setVisibility(canWrite ? View.GONE : View.VISIBLE);
        syncServiceStatus();
        syncNotificationVisibility();
        int returnedPermission = pendingServicePermission;
        pendingServicePermission = 0;
        if (returnedPermission == 0 && allowed && canWrite && !RotationService.isRunning()
                && preferences.getBoolean(ENABLED, false)) {
            startMonitoring(true);
        }
        if ((returnedPermission == WAITING_FOR_OVERLAY && allowed)
                || (returnedPermission == WAITING_FOR_ROTATION_SETTINGS && canWrite)) {
            requestStart();
        } else if (preparedInstall >= 0) {
            installPreparedUpdate();
        } else if (pendingUpdate != null) {
            GitHubUpdates.Release release = pendingUpdate;
            pendingUpdate = null;
            if (pendingManualUpdate || preferences.getBoolean(UPDATE_PROMPTS, true)) showUpdate(release);
            pendingManualUpdate = false;
        } else if (cancelDownload == null && waitingToDownload == null && preferences.getBoolean(UPDATE_PROMPTS, true)
                && SystemClock.elapsedRealtime() - lastAutoCheck >= AUTO_UPDATE_INTERVAL_MS) {
            lastAutoCheck = SystemClock.elapsedRealtime();
            checkUpdate(false);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        removePreview();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("pendingServicePermission", pendingServicePermission);
        if (waitingToDownload != null) {
            Bundle update = new Bundle();
            update.putString("tag", waitingToDownload.tag);
            update.putString("url", waitingToDownload.download);
            update.putString("digest", waitingToDownload.sha256);
            update.putLong("size", waitingToDownload.bytes);
            state.putBundle("waitingToDownload", update);
        }
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        if (cancelDownload != null) cancelDownload.set(true);
        if (preparedInstall >= 0) ApkUpdater.abandon(this, preparedInstall);
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        preferences.unregisterOnSharedPreferenceChangeListener(changes);
        RotationService.stopObservingState(syncCallback);
        super.onStop();
    }

    private void addServiceControls() {
        LinearLayout controls = card();
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(15), dp(11), dp(11), dp(11));
        LinearLayout words = column();
        words.addView(text(getString(R.string.rotation_service), 17, ink, true));
        serviceStatus = text(getString(R.string.service_inactive), 13, muted, false);
        add(words, serviceStatus, 2);
        header.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        serviceSwitch = new Switch(this);
        serviceSwitch.setContentDescription(getString(R.string.rotation_service));
        serviceSwitch.setMinHeight(dp(48));
        serviceSwitch.setOnCheckedChangeListener((button, enabled) -> {
            if (syncingSwitch) return;
            if (enabled) {
                requestStart();
            } else {
                pendingServicePermission = 0;
                preferences.edit().putBoolean(ENABLED, false).apply();
                stopService(new Intent(this, RotationService.class));
                serviceStatus.setText(R.string.service_inactive);
            }
        });
        header.addView(serviceSwitch);
        controls.addView(header);
        permissionLink = action(getString(R.string.grant_overlay));
        permissionLink.setOnClickListener(v -> openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true));
        controls.addView(permissionLink);
        rotationPermissionLink = action(getString(R.string.rotation_permission));
        rotationPermissionLink.setOnClickListener(v -> explainRotationPermission(false));
        controls.addView(rotationPermissionLink);
        add(content, controls, 16);
    }

    private void syncServiceStatus() {
        if (serviceSwitch == null) return;
        boolean enabled = preferences.getBoolean(ENABLED, false);
        boolean active = enabled && RotationService.isRunning();
        syncingSwitch = true;
        serviceSwitch.setChecked(enabled);
        syncingSwitch = false;
        int status = R.string.service_inactive;
        if (active) status = R.string.service_active;
        else if (enabled) status = RotationService.hasRequiredPermissions(this)
                ? R.string.service_paused : R.string.service_missing_permissions;
        serviceStatus.setText(status);
    }

    private void requestStart() {
        if (!Settings.canDrawOverlays(this)) {
            syncServiceStatus();
            pendingServicePermission = WAITING_FOR_OVERLAY;
            if (!openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true)) pendingServicePermission = 0;
            return;
        }
        if (!Settings.System.canWrite(this)) {
            syncServiceStatus();
            explainRotationPermission(true);
            return;
        }
        if (getSystemService(SensorManager.class).getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) {
            Toast.makeText(this, R.string.no_sensor, Toast.LENGTH_LONG).show();
            syncServiceStatus();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !preferences.getBoolean("notification_requested", false)) {
            preferences.edit().putBoolean("notification_requested", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
        } else {
            startMonitoring();
        }
    }

    private void explainRotationPermission(boolean continueStarting) {
        new AlertDialog.Builder(this).setTitle(R.string.rotation_permission)
                .setMessage(R.string.rotation_permission_explanation)
                .setNegativeButton(getString(R.string.later), null)
                .setPositiveButton(getString(R.string.open_settings), (dialog, which) -> {
                    if (continueStarting) pendingServicePermission = WAITING_FOR_ROTATION_SETTINGS;
                    if (!openSettings(Settings.ACTION_MANAGE_WRITE_SETTINGS, true)) pendingServicePermission = 0;
                }).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(requestCode, permissions, result);
        if (requestCode == NOTIFICATIONS && result.length > 0) startMonitoring();
    }

    private void startMonitoring() {
        startMonitoring(false);
    }

    private void startMonitoring(boolean resume) {
        if (!resume) preferences.edit().putBoolean(ENABLED, true).apply();
        try {
            startForegroundService(resume ? RotationService.resumeIntent(this) : new Intent(this, RotationService.class));
            serviceStatus.setText(R.string.service_enabling);
        } catch (IllegalStateException | SecurityException exception) {
            syncServiceStatus();
            Toast.makeText(this, R.string.start_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void addPreview() {
        LinearLayout block = new LinearLayout(this);
        block.setGravity(Gravity.CENTER_VERTICAL);
        block.setPadding(dp(16), dp(16), dp(16), dp(16));
        block.setBackground(rounded(getColor(R.color.preview_panel), 17, 0));
        LinearLayout words = column();
        words.addView(text(getString(R.string.bubble_preview), 19, ink, true));
        add(words, text(getString(R.string.bubble_preview_summary), 13, muted, false), 3);
        block.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        sample = new BubbleIcon(this);
        sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        block.addView(sample);
        block.setOnClickListener(v -> showPreview(false));
        block.setOnLongClickListener(v -> {
            holdingPreview = true;
            showPreview(true);
            return true;
        });
        block.setOnTouchListener((view, event) -> {
            if (holdingPreview && (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                removePreview();
            }
            return false;
        });
        refreshPreview();
        add(content, block, 12);
    }

    private void refreshPreview() {
        if (sample == null) return;
        int size = dp(preferences.getInt(SIZE, 52));
        if (sample.getLayoutParams().width != size) {
            sample.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        }
        sample.appearance(preferences, 1);
        updateFloatingPreview();
    }

    private void updateFloatingPreview() {
        if (floatingPreview == null) return;
        WindowManager.LayoutParams layout = floatingPreview.parameters();
        int size = dp(preferences.getInt(SIZE, 52));
        int margin = dp(BUBBLE_EDGE_DP);
        layout.width = layout.height = size;
        if (Build.VERSION.SDK_INT >= 30) {
            layout.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            layout.setFitInsetsIgnoringVisibility(true);
        }
        Display display = Build.VERSION.SDK_INT >= 30 ? getDisplay() : null;
        if (display == null) display = getWindowManager().getDefaultDisplay();
        int rotation = display.getRotation();
        if (usesAdaptivePosition(preferences)) {
            int upright = isNaturalLandscape(display) ? Surface.ROTATION_90 : Surface.ROTATION_0;
            layout.gravity = adaptiveGravity(preferences, rotation, upright);
            layout.x = layout.y = margin;
        } else {
            PointF relative = positionFor(preferences, rotation);
            int availableWidth = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
            int availableHeight = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
            layout.gravity = Gravity.TOP | Gravity.LEFT;
            layout.x = margin + Math.round(Math.max(0, availableWidth - size - 2 * margin) * relative.x);
            layout.y = margin + Math.round(Math.max(0, availableHeight - size - 2 * margin) * relative.y);
        }
        try {
            floatingPreview.update(preferences, layout, Surface.ROTATION_90, Surface.ROTATION_0, false);
        } catch (WindowManager.BadTokenException | WindowManager.InvalidDisplayException unavailable) {
            removePreview();
        }
    }

    private void showPreview(boolean held) {
        if (!resumed || isFinishing() || isDestroyed()) return;
        root.removeCallbacks(clearPreview);
        if (floatingPreview != null && floatingPreview.slidesIn()) {
            floatingPreview.dismiss();
            floatingPreview = null;
        }
        boolean wasShowing = floatingPreview != null;
        if (!wasShowing) floatingPreview = new BubbleWindow(this);
        updateFloatingPreview();
        if (floatingPreview != null) {
            if (wasShowing) floatingPreview.replayMotion();
            if (!held) root.postDelayed(clearPreview, 2600);
        }
    }

    private void removePreview() {
        holdingPreview = false;
        root.removeCallbacks(clearPreview);
        if (floatingPreview != null) {
            floatingPreview.dismiss();
            floatingPreview = null;
        }
    }

    private void addAppearance() {
        LinearLayout customization = section(getString(R.string.bubble_appearance));
        TextView style = choice(customization, getString(R.string.bubble_theme),
                getResources().getStringArray(R.array.bubble_styles), THEME, 0);
        TextView glass = row(customization, getString(R.string.glass_effects), getString(R.string.glass_effects_summary));
        ((View) glass.getParent().getParent()).setOnClickListener(v -> showGlassOptions(style));
        colorOption(customization, getString(R.string.bubble_color), BACKGROUND, DEFAULT_BACKGROUND);
        colorOption(customization, getString(R.string.icon_color), FOREGROUND, DEFAULT_FOREGROUND);
        choice(customization, getString(R.string.icon_shape), getResources().getStringArray(R.array.icons), ICON, 0);
        choice(customization, getString(R.string.icon_motion),
                getResources().getStringArray(R.array.icon_motion_styles), ICON_MOTION, 0);
        addBubbleMotion(customization);
        String[] positions = getResources().getStringArray(R.array.positions);
        int selected = number(preferences, POSITION, ADAPTIVE_POSITION, ADAPTIVE_POSITION);
        TextView position = row(customization, getString(R.string.position), positions[selected]);
        ((View) position.getParent().getParent()).setOnClickListener(v -> choose(getString(R.string.bubble_position), positions,
                number(preferences, POSITION, ADAPTIVE_POSITION, ADAPTIVE_POSITION), index -> {
                    if (index == CUSTOM_POSITION) {
                        customPosition(position);
                    } else if (index == ADAPTIVE_POSITION) {
                        preferences.edit().remove(POSITION).apply();
                        position.setText(positions[index]);
                    } else {
                        preferences.edit().putInt(POSITION, index).apply();
                        position.setText(positions[index]);
                    }
                }));
        TextView adaptive = row(customization, getString(R.string.adaptive_corners_title),
                getString(R.string.adaptive_corners_summary));
        ((View) adaptive.getParent().getParent()).setOnClickListener(v -> showAdaptiveCorners());

        LinearLayout sizePanel = column();
        sizePanel.setPadding(dp(15), dp(9), dp(15), dp(10));
        TextView size = text("", 15, ink, true);
        SeekBar slider = new SeekBar(this);
        slider.setMax(56);
        slider.setContentDescription(getString(R.string.size));
        slider.setProgress(preferences.getInt(SIZE, 52) - 36);
        size.setText(getString(R.string.bubble_size, 36 + slider.getProgress()));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                size.setText(getString(R.string.bubble_size, 36 + progress));
                if (fromUser) preferences.edit().putInt(SIZE, 36 + progress).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        sizePanel.addView(size);
        sizePanel.addView(slider);
        customization.addView(sizePanel);
    }

    private void addBubbleMotion(LinearLayout customization) {
        String title = getString(R.string.bubble_motion);
        String[] options = getResources().getStringArray(R.array.bubble_motion_styles);
        int current = number(preferences, BUBBLE_MOTION, 0, SLIDE_BUBBLE);
        TextView motion = row(customization, title, options[current]);
        Switch slideOut = switchRow(customization, getString(R.string.bubble_slide_out),
                getString(R.string.bubble_slide_out_summary));
        slideOut.setChecked(preferences.getBoolean(BUBBLE_SLIDE_OUT, false));
        LinearLayout slideOptions = column();
        choice(slideOptions, getString(R.string.slide_edge), getResources().getStringArray(R.array.slide_edges),
                SLIDE_EDGE, SLIDE_AUTOMATIC);
        customization.addView(slideOptions);
        Runnable refreshSlideOptions = () -> {
            boolean slideIn = number(preferences, BUBBLE_MOTION, 0, SLIDE_BUBBLE) == SLIDE_BUBBLE;
            slideOptions.setVisibility(slideIn || slideOut.isChecked() ? View.VISIBLE : View.GONE);
        };
        refreshSlideOptions.run();
        slideOut.setOnCheckedChangeListener((button, enabled) -> {
            preferences.edit().putBoolean(BUBBLE_SLIDE_OUT, enabled).apply();
            refreshSlideOptions.run();
        });
        ((View) motion.getParent().getParent()).setOnClickListener(view ->
                choose(title, options, number(preferences, BUBBLE_MOTION, 0, SLIDE_BUBBLE), selected -> {
                    preferences.edit().putInt(BUBBLE_MOTION, selected).apply();
                    motion.setText(options[selected]);
                    refreshSlideOptions.run();
                }));
    }

    private void showAdaptiveCorners() {
        LinearLayout panel = column();
        String[] directions = getResources().getStringArray(R.array.adaptive_directions);
        String[] corners = getResources().getStringArray(R.array.adaptive_corners);
        TextView transitions = row(panel, getString(R.string.adaptive_transitions),
                getString(R.string.adaptive_transitions_summary));
        ((View) transitions.getParent().getParent()).setOnClickListener(v ->
                choose(getString(R.string.adaptive_choose_origin), directions, -1,
                        from -> showAdaptiveTransitions(from, directions, corners)));
        for (int i = 0; i < directions.length; i++) {
            int direction = i;
            TextView value = row(panel, directions[i], corners[adaptiveCorner(preferences, i)]);
            ((View) value.getParent().getParent()).setOnClickListener(view -> choose(directions[direction], corners,
                    adaptiveCorner(preferences, direction), corner -> {
                        preferences.edit().putInt(ADAPTIVE_CORNER_KEY + direction, corner).apply();
                        value.setText(corners[corner]);
                    }));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new AlertDialog.Builder(this).setTitle(R.string.adaptive_corners_title)
                .setView(scroll).setPositiveButton(R.string.close, null).show();
    }

    private void showAdaptiveTransitions(int from, String[] directions, String[] corners) {
        LinearLayout panel = column();
        for (int i = 0; i < directions.length; i++) {
            if (i == from) continue;
            int to = i;
            String title = getString(R.string.adaptive_to, directions[to]);
            String[] options = new String[corners.length + 2];
            options[0] = getString(R.string.adaptive_use_preset, corners[defaultTransitionCorner(preferences, from, to)]);
            options[1] = getString(R.string.adaptive_use_destination, corners[adaptiveCorner(preferences, to)]);
            System.arraycopy(corners, 0, options, 2, corners.length);
            int selected = adaptiveTransitionCorner(preferences, from, to) - USE_PRESET_CORNER;
            TextView value = row(panel, title, options[selected]);
            ((View) value.getParent().getParent()).setOnClickListener(v -> {
                choose(title, options, adaptiveTransitionCorner(preferences, from, to) - USE_PRESET_CORNER, index -> {
                    String key = adaptiveTransitionKey(from, to);
                    SharedPreferences.Editor edit = preferences.edit();
                    if (index == 0) edit.remove(key);
                    else edit.putInt(key, index + USE_PRESET_CORNER);
                    edit.apply();
                    value.setText(options[index]);
                });
            });
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new AlertDialog.Builder(this).setTitle(getString(R.string.adaptive_from, directions[from]))
                .setView(scroll).setPositiveButton(R.string.close, null).show();
    }

    private void showGlassOptions(TextView style) {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout body = column();
        if (landscape) body.setOrientation(LinearLayout.HORIZONTAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(8));
        LinearLayout samplePanel = column();
        body.addView(samplePanel, landscape
                ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2));
        LinearLayout panel = column();
        if (landscape) panel.setPadding(dp(16), 0, 0, 0);
        GlassPreview preview = new GlassPreview(this, preferences);
        samplePanel.addView(text(getString(R.string.glass_live_preview), 14, ink, true));
        LinearLayout.LayoutParams previewLayout = new LinearLayout.LayoutParams(-1, dp(116));
        previewLayout.topMargin = dp(6);
        preview.setBackground(rounded(getColor(R.color.preview_panel), 12, 0));
        preview.setClipToOutline(true);
        samplePanel.addView(preview, previewLayout);
        if (preferences.getInt(THEME, 0) == 0) {
            add(samplePanel, text(getString(R.string.glass_preview_hint), 13, muted, false), 6);
        }
        String blurLabel = getString(R.string.glass_blur);
        String depthLabel = getString(R.string.glass_depth);
        String tintLabel = getString(R.string.glass_tint);
        SeekBar blur = effectSlider(panel, blurLabel, 0, 40, preferences.getInt(GLASS_BLUR, DEFAULT_BLUR_DP),
                value -> getString(R.string.effect_dp, blurLabel, value));
        add(panel, text(getString(preview.canBlur() ? R.string.glass_blur_hint : R.string.glass_blur_unavailable),
                12, muted, false), 0);
        SeekBar depth = effectSlider(panel, depthLabel, -100, 100,
                preferences.getInt(GLASS_DEPTH, DEFAULT_DEPTH),
                value -> value == 0 ? getString(R.string.glass_flat)
                        : getString(value < 0 ? R.string.glass_concave : R.string.glass_convex, Math.abs(value)));
        add(panel, text(getString(R.string.glass_depth_hint), 12, muted, false), 0);
        SeekBar tint = effectSlider(panel, tintLabel, 0, 100, preferences.getInt(GLASS_TINT, DEFAULT_TINT),
                value -> getString(R.string.effect_percent, tintLabel, value));
        Runnable render = () -> preview.update(blur.getProgress(), depth.getProgress(), tint.getProgress());
        bindEffectSlider(blur, render);
        bindEffectSlider(depth, render);
        bindEffectSlider(tint, render);
        render.run();

        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        body.addView(scroll, landscape
                ? new LinearLayout.LayoutParams(0, -2, 1.35f) : new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle(R.string.glass_effects).setView(body)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, (dialog, which) -> {
                    preferences.edit().putInt(THEME, 1).putInt(GLASS_BLUR, blur.getProgress())
                            .putInt(GLASS_DEPTH, depth.getProgress()).putInt(GLASS_TINT, tint.getProgress()).apply();
                    style.setText(getResources().getStringArray(R.array.bubble_styles)[1]);
                }).show();
    }

    private SeekBar effectSlider(LinearLayout panel, String label, int min, int max, int value,
                                 IntFunction<String> describe) {
        TextView amount = text(describe.apply(value), 14, ink, false);
        add(panel, amount, 9);
        SeekBar slider = new SeekBar(this);
        slider.setMin(min);
        slider.setMax(max);
        slider.setProgress(value);
        slider.setContentDescription(label);
        slider.setTag(new EffectLabel(amount, describe));
        panel.addView(slider);
        return slider;
    }

    private static final class EffectLabel {
        final TextView view;
        final IntFunction<String> describe;

        EffectLabel(TextView view, IntFunction<String> describe) {
            this.view = view;
            this.describe = describe;
        }
    }

    private void bindEffectSlider(SeekBar slider, Runnable render) {
        EffectLabel label = (EffectLabel) slider.getTag();
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                label.view.setText(label.describe.apply(progress));
                render.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    private void addAppAppearance() {
        LinearLayout app = section(getString(R.string.app_appearance));
        String[] themes = getResources().getStringArray(R.array.app_themes);
        int theme = number(preferences, APP_THEME, 0, 2);
        TextView themeValue = row(app, getString(R.string.app_theme), themes[theme]);
        ((View) themeValue.getParent().getParent()).setOnClickListener(v ->
                choose(getString(R.string.app_theme), themes, theme, index -> {
                    if (index == theme) return;
                    preferences.edit().putInt(APP_THEME, index).apply();
                    recreate();
                }));
        String[] languages = getResources().getStringArray(R.array.languages);
        int language = AppConfiguration.languageIndex(preferences);
        TextView languageValue = row(app, getString(R.string.app_language), languages[language]);
        ((View) languageValue.getParent().getParent()).setOnClickListener(v ->
                choose(getString(R.string.app_language), languages, language, index -> {
                    if (index == language) return;
                    preferences.edit().putString(LANGUAGE, AppConfiguration.languageAt(index)).apply();
                    recreate();
                }));
    }

    private void customPosition(TextView status) {
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(10), dp(20), 0);
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(rounded(getColor(R.color.preview_panel), 12, 0));
        panel.addView(preview, new LinearLayout.LayoutParams(-1, dp(154)));
        BubbleIcon marker = new BubbleIcon(this);
        marker.appearance(preferences, 1);
        preview.addView(marker, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.LEFT));

        PointF initial = positionFor(preferences, Surface.ROTATION_0);
        SeekBar across = coordinateSlider(panel, getString(R.string.position_horizontal), initial.x);
        SeekBar down = coordinateSlider(panel, getString(R.string.position_vertical), initial.y);
        Runnable place = () -> {
            marker.setTranslationX(dp(6) + Math.max(0, preview.getWidth() - dp(48)) * (across.getProgress() / 100f));
            marker.setTranslationY(dp(6) + Math.max(0, preview.getHeight() - dp(48)) * (down.getProgress() / 100f));
        };
        SeekBar.OnSeekBarChangeListener drag = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { place.run(); }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        };
        across.setOnSeekBarChangeListener(drag);
        down.setOnSeekBarChangeListener(drag);
        preview.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> place.run());
        new AlertDialog.Builder(this).setTitle(getString(R.string.position_custom)).setView(panel)
                .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.save), (dialog, which) -> {
                    preferences.edit().putInt(POSITION, CUSTOM_POSITION)
                            .putInt(POSITION_X, across.getProgress()).putInt(POSITION_Y, down.getProgress()).apply();
                    status.setText(getResources().getStringArray(R.array.positions)[CUSTOM_POSITION]);
                }).show();
    }

    private SeekBar coordinateSlider(LinearLayout panel, String label, float fraction) {
        add(panel, text(label, 14, ink, false), 9);
        SeekBar slider = new SeekBar(this);
        // Screen coordinates increase from the left, including in right-to-left languages.
        slider.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        slider.setMax(100);
        slider.setProgress(Math.round(fraction * 100));
        slider.setContentDescription(label);
        panel.addView(slider);
        return slider;
    }

    private void addBehavior() {
        LinearLayout behavior = section(getString(R.string.rotation_behavior));
        addRotationScope(behavior);
        toggle(behavior, getString(R.string.hold_orientation_fallback),
                getString(R.string.hold_orientation_summary), HOLD_ORIENTATION, false);
        toggle(behavior, getString(R.string.auto_portrait), getString(R.string.auto_portrait_summary),
                PORTRAIT_AUTO, false);
        toggle(behavior, getString(R.string.portrait_after_lock), getString(R.string.portrait_after_lock_summary),
                PORTRAIT_LOCK, false);
        toggle(behavior, getString(R.string.suggest_on_app_change), getString(R.string.suggest_on_app_change_summary),
                SUGGEST_ON_APP_CHANGE, true);
        choice(behavior, getString(R.string.sensitivity), getResources().getStringArray(R.array.sensitivity_levels), SENSITIVITY, 1);
        TextView duration = row(behavior, getString(R.string.duration), durationLabel());
        ((View) duration.getParent().getParent()).setOnClickListener(v -> choose(getString(R.string.duration), getResources().getStringArray(R.array.durations),
                durationIndex(), index -> {
                    preferences.edit().putInt(DURATION, DURATIONS_SECONDS[index]).apply();
                    duration.setText(getResources().getStringArray(R.array.durations)[index]);
                }));
        toggle(behavior, getString(R.string.tap_vibration), null, VIBRATE, false);
        toggle(behavior, getString(R.string.behind_keyboard), getString(R.string.behind_keyboard_summary),
                BEHIND_KEYBOARD, true);
    }

    private void addRotationScope(LinearLayout behavior) {
        String title = getString(R.string.rotation_scope);
        String[] choices = getResources().getStringArray(R.array.rotation_scopes);
        boolean scoped = preferences.getBoolean(RESTORE_ROTATION_ON_APP_CHANGE, false);
        TextView scope = row(behavior, title, choices[scoped ? 1 : 0]);
        ((View) scope.getParent().getParent()).setOnClickListener(view -> choose(title, choices,
                preferences.getBoolean(RESTORE_ROTATION_ON_APP_CHANGE, false) ? 1 : 0, index -> {
                    preferences.edit().putBoolean(RESTORE_ROTATION_ON_APP_CHANGE, index == 1).apply();
                    scope.setText(choices[index]);
                    if (index == 1 && !ForegroundAppTracker.canReadUsage(this)) {
                        new AlertDialog.Builder(this).setTitle(title)
                                .setMessage(R.string.rotation_scope_usage_explanation)
                                .setNegativeButton(R.string.later, null)
                                .setPositiveButton(R.string.open_usage_access, (dialog, which) ->
                                        openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false)).show();
                    }
                }));
    }

    private void addAppRules() {
        LinearLayout rules = section(getString(R.string.per_app_rules));
        Switch enableRules = toggle(rules, getString(R.string.enable_app_rules),
                getString(R.string.enable_app_rules_summary), RULES_ENABLED, false);
        enableRules.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(RULES_ENABLED, checked).apply();
            if (checked && !ForegroundAppTracker.canReadUsage(this)) {
                new AlertDialog.Builder(this).setTitle(R.string.app_rules)
                        .setMessage(R.string.usage_access_explanation)
                        .setNegativeButton(getString(R.string.later), null)
                        .setPositiveButton(getString(R.string.open_usage_access), (dialog, which) ->
                                openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false)).show();
            }
        });
        TextView detail = row(rules, getString(R.string.choose_apps), getString(R.string.choose_apps_summary));
        ((View) detail.getParent().getParent()).setOnClickListener(v -> {
            if (ForegroundAppTracker.canReadUsage(this)) {
                enableRules.setChecked(true);
                openApps();
            } else {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.app_rules)
                        .setMessage(R.string.usage_access_explanation)
                        .setNegativeButton(getString(R.string.cancel), null)
                        .setNeutralButton(getString(R.string.configure_first), (dialog, which) -> openApps())
                        .setPositiveButton(getString(R.string.open_usage_access), (dialog, which) ->
                                openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false))
                        .show();
            }
        });
    }

    private void addServiceOptions() {
        LinearLayout service = section(getString(R.string.service));
        toggle(service, getString(R.string.start_after_restart), getString(R.string.start_after_restart_summary),
                START_AT_BOOT, false);
        TextView background = row(service, getString(R.string.background_running),
                getString(R.string.background_running_summary));
        ((View) background.getParent().getParent()).setOnClickListener(view -> showBackgroundSettings());
        RotationService.ensureNotificationChannel(this);
        notificationVisibility = switchRow(service, getString(R.string.show_monitoring),
                getString(R.string.show_monitoring_summary));
        notificationVisibility.setOnClickListener(view -> {
            syncNotificationVisibility();
            NotificationManager manager = getSystemService(NotificationManager.class);
            Intent intent = new Intent(manager.areNotificationsEnabled()
                    ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, RotationService.CHANNEL);
            openSettings(intent);
        });
        toggle(service, getString(R.string.stop_shortcut), null, NOTIFICATION_SHORTCUT, true);
    }

    private void showBackgroundSettings() {
        boolean xiaomi = isXiaomiBrand(Build.MANUFACTURER) || isXiaomiBrand(Build.BRAND);
        String message = getString(xiaomi ? R.string.background_hyperos : R.string.background_android);
        if (Build.VERSION.SDK_INT >= 28 && getSystemService(ActivityManager.class).isBackgroundRestricted()) {
            message = getString(R.string.background_restricted) + "\n\n" + message;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(R.string.background_running)
                .setMessage(message).setNegativeButton(R.string.close, null);
        if (!xiaomi) {
            builder.setPositiveButton(R.string.open_app_info, (dialog, which) ->
                    openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)).show();
            return;
        }
        AlertDialog dialog = builder.setNeutralButton(R.string.open_app_info, (whichDialog, which) ->
                        openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true))
                .setPositiveButton(R.string.open_background_autostart, null).show();
        String instructions = message;
        Button autostart = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        autostart.setOnClickListener(view -> {
            if (openXiaomiAutostart()) {
                dialog.dismiss();
                return;
            }
            dialog.setMessage(getString(R.string.autostart_shortcut_unavailable) + "\n\n" + instructions);
            autostart.setText(R.string.open_settings);
            autostart.setOnClickListener(button -> {
                if (openSettings(Settings.ACTION_SETTINGS, false)) dialog.dismiss();
            });
        });
    }

    private static boolean isXiaomiBrand(String brand) {
        return "xiaomi".equalsIgnoreCase(brand) || "redmi".equalsIgnoreCase(brand)
                || "poco".equalsIgnoreCase(brand);
    }

    private boolean openXiaomiAutostart() {
        String securityCenter = "com.miui.securitycenter";
        // HyperOS and MIUI builds can expose either of these routes to the autostart list.
        Intent[] routes = {
                new Intent().setClassName(securityCenter, "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                new Intent("miui.intent.action.OP_AUTO_START").setPackage(securityCenter)
        };
        for (Intent route : routes) {
            try {
                startActivity(route);
                return true;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                // Try the next route, then let the user navigate through Settings if both fail.
            }
        }
        return false;
    }

    private void syncNotificationVisibility() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(RotationService.CHANNEL);
        notificationVisibility.setChecked(manager.areNotificationsEnabled()
                && channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private void addSettingsBackup() {
        LinearLayout backup = section(getString(R.string.settings_backup));
        TextView export = row(backup, getString(R.string.settings_export), getString(R.string.settings_export_summary));
        ((View) export.getParent().getParent()).setOnClickListener(view -> pickSettingsFile(true));
        TextView restore = row(backup, getString(R.string.settings_import), getString(R.string.settings_import_summary));
        ((View) restore.getParent().getParent()).setOnClickListener(view -> pickSettingsFile(false));
    }

    private void pickSettingsFile(boolean export) {
        if (backupBusy) return;
        Intent picker = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(export ? "application/json" : "*/*");
        if (export) picker.putExtra(Intent.EXTRA_TITLE, "RotationLockBubble-settings.json");
        try {
            startActivityForResult(picker, export ? EXPORT_SETTINGS : IMPORT_SETTINGS);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Toast.makeText(this, R.string.settings_picker_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void transferSettings(Uri file, boolean export) {
        if (backupBusy) return;
        if (!ContentResolver.SCHEME_CONTENT.equals(file.getScheme())) {
            Toast.makeText(this, export ? R.string.settings_export_failed : R.string.settings_import_failed,
                    Toast.LENGTH_LONG).show();
            return;
        }
        backupBusy = true;
        new Thread(() -> {
            Map<String, Object> imported = null;
            int message = R.string.settings_export_success;
            try {
                if (export) {
                    Map<String, ?> snapshot = preferences.getAll();
                    try (OutputStream output = getContentResolver().openOutputStream(file)) {
                        if (output == null) throw new IOException("No document output stream");
                        SettingsBackup.write(snapshot, output);
                    }
                } else {
                    try (InputStream input = getContentResolver().openInputStream(file)) {
                        if (input == null) throw new IOException("No document input stream");
                        imported = SettingsBackup.read(input);
                    }
                }
            } catch (SettingsBackup.InvalidBackup invalid) {
                message = R.string.settings_invalid_backup;
            } catch (IOException | SecurityException | IllegalArgumentException unavailable) {
                imported = null;
                message = export ? R.string.settings_export_failed : R.string.settings_import_failed;
            }
            Map<String, Object> restored = imported;
            int result = message;
            runOnUiThread(() -> {
                backupBusy = false;
                if (isFinishing() || isDestroyed()) return;
                if (restored == null) Toast.makeText(this, result, Toast.LENGTH_LONG).show();
                else confirmSettingsImport(restored);
            });
        }, "rotation-settings-backup").start();
    }

    private void confirmSettingsImport(Map<String, Object> settings) {
        new AlertDialog.Builder(this).setTitle(R.string.settings_import)
                .setMessage(R.string.settings_import_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.settings_import, (dialog, which) -> {
                    SettingsBackup.restore(preferences, settings);
                    if (!preferences.getBoolean(ENABLED, false)) stopService(new Intent(this, RotationService.class));
                    Toast.makeText(this, R.string.settings_import_success, Toast.LENGTH_LONG).show();
                    recreate();
                }).show();
    }

    private void showUpdateSettings() {
        LinearLayout settings = column();
        settings.setPadding(dp(12), dp(10), dp(12), 0);
        toggle(settings, getString(R.string.show_update_prompt), getString(R.string.show_update_prompt_summary),
                UPDATE_PROMPTS, true);
        new AlertDialog.Builder(this).setTitle(getString(R.string.check_update))
                .setView(settings)
                .setNeutralButton(getString(R.string.github_releases), (dialog, which) -> openRelease(GitHubUpdates.RELEASES_URL + "/latest"))
                .setNegativeButton(getString(R.string.close), null)
                .setPositiveButton(getString(R.string.check_now), (dialog, which) -> checkUpdate(true)).show();
    }

    private void checkUpdate(boolean manual) {
        manualUpdateRequested |= manual;
        if (checkingUpdate) {
            if (manual) Toast.makeText(this, getString(R.string.checking_github), Toast.LENGTH_SHORT).show();
            return;
        }
        checkingUpdate = true;
        if (manual) Toast.makeText(this, getString(R.string.checking_releases), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            GitHubUpdates.Release release;
            try {
                release = GitHubUpdates.latest();
            } catch (java.io.IOException | org.json.JSONException unavailable) {
                release = null;
            }
            GitHubUpdates.Release result = release;
            runOnUiThread(() -> {
                boolean requested = manualUpdateRequested;
                manualUpdateRequested = false;
                showCheckResult(result, requested);
            });
        }, "rotation-update-check").start();
    }

    private void showCheckResult(GitHubUpdates.Release release, boolean manual) {
        checkingUpdate = false;
        if (isFinishing() || isDestroyed()) return;
        if (release == null) {
            if (manual && resumed) {
                new AlertDialog.Builder(this).setTitle(getString(R.string.check_update)).setMessage(R.string.github_unavailable)
                        .setPositiveButton(getString(R.string.close), null)
                        .setNeutralButton(getString(R.string.github_releases), (dialog, which) -> openRelease(GitHubUpdates.RELEASES_URL + "/latest"))
                        .show();
            }
            return;
        }
        if (!GitHubUpdates.isNewer(release.tag, BuildConfig.VERSION_NAME)) {
            if (manual && resumed) showReleaseNotes(release, false);
            return;
        }
        if (!manual && !preferences.getBoolean(UPDATE_PROMPTS, true)) return;
        if (resumed) showUpdate(release);
        else {
            pendingUpdate = release;
            pendingManualUpdate = manual;
        }
    }

    private void showUpdate(GitHubUpdates.Release release) {
        showReleaseNotes(release, true);
    }

    private void showReleaseNotes(GitHubUpdates.Release release, boolean updateAvailable) {
        LinearLayout panel = column();
        panel.setPadding(dp(22), dp(8), dp(22), 0);
        if (!updateAvailable) add(panel, text(getString(R.string.up_to_date), 14, muted, false), 8);
        TextView print = text(release.notes.isEmpty() ? getString(R.string.read_release_notes) : release.notes,
                14, ink, false);
        print.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        print.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
        ScrollView notes = new ScrollView(this);
        notes.addView(print);
        int maxHeight = Math.min(dp(280), getResources().getDisplayMetrics().heightPixels / 3);
        notes.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t > maxHeight) {
                notes.getLayoutParams().height = maxHeight;
                notes.requestLayout();
            }
        });
        panel.addView(notes, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(getString(updateAvailable ? R.string.update_available : R.string.version_current, release.tag))
                .setView(panel);
        String language = AppConfiguration.language(preferences);
        Button translate = null;
        if (!"en".equals(language) && !release.notes.isEmpty()) {
            translate = new Button(this);
            translate.setText(R.string.translate_release_notes);
            add(panel, translate, 4);
        }
        if (updateAvailable) {
            CheckBox suppress = new CheckBox(this);
            suppress.setText(R.string.hide_update_prompts);
            add(panel, suppress, 8);
            builder.setNegativeButton(R.string.later, (dialog, which) -> {
                if (suppress.isChecked()) preferences.edit().putBoolean(UPDATE_PROMPTS, false).apply();
            });
            builder.setPositiveButton(R.string.update_now, (dialog, which) -> requestUpdateInstall(release));
        } else {
            builder.setNeutralButton(R.string.github_releases,
                    (dialog, which) -> openRelease(GitHubUpdates.RELEASES_URL + "/tag/" + release.tag));
            builder.setPositiveButton(R.string.close, null);
        }
        AlertDialog dialog = builder.show();
        if (translate != null) bindNotesTranslation(dialog, translate, notes, print, release, language);
    }

    private void bindNotesTranslation(AlertDialog dialog, Button button, ScrollView notes, TextView print,
                                      GitHubUpdates.Release release, String language) {
        button.setOnClickListener(view -> {
            button.setEnabled(false);
            button.setText(R.string.translating_release_notes);
            new Thread(() -> {
                String translated = null;
                int error = R.string.release_translation_missing;
                try {
                    translated = GitHubUpdates.translatedNotes(release, language);
                } catch (IOException | org.json.JSONException unavailable) {
                    error = R.string.release_translation_failed;
                }
                String result = translated;
                int message = error;
                runOnUiThread(() -> {
                    if (!dialog.isShowing() || isFinishing() || isDestroyed()) return;
                    button.setEnabled(true);
                    if (result == null) {
                        button.setText(R.string.translate_release_notes);
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    print.setText(result);
                    notes.scrollTo(0, 0);
                    button.setText(R.string.show_original_release_notes);
                    button.setOnClickListener(new View.OnClickListener() {
                        private boolean showingTranslation = true;

                        @Override
                        public void onClick(View view) {
                            showingTranslation = !showingTranslation;
                            print.setText(showingTranslation ? result : release.notes);
                            notes.scrollTo(0, 0);
                            button.setText(showingTranslation
                                    ? R.string.show_original_release_notes : R.string.translate_release_notes);
                        }
                    });
                });
            }, "rotation-release-notes").start();
        });
    }

    private void requestUpdateInstall(GitHubUpdates.Release release) {
        if (cancelDownload != null || preparedInstall >= 0) return;
        if (getPackageManager().canRequestPackageInstalls()) {
            downloadUpdate(release);
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.update_install_permission)
                .setMessage(R.string.update_install_permission_summary)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                    waitingToDownload = release;
                    try {
                        startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName())), INSTALL_PERMISSION);
                    } catch (ActivityNotFoundException | SecurityException blocked) {
                        waitingToDownload = null;
                        Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == EXPORT_SETTINGS || request == IMPORT_SETTINGS) {
            if (result == RESULT_OK && data != null && data.getData() != null) {
                transferSettings(data.getData(), request == EXPORT_SETTINGS);
            }
            return;
        }
        if (request != INSTALL_PERMISSION || waitingToDownload == null) return;
        GitHubUpdates.Release release = waitingToDownload;
        waitingToDownload = null;
        if (getPackageManager().canRequestPackageInstalls()) downloadUpdate(release);
    }

    private void downloadUpdate(GitHubUpdates.Release release) {
        AtomicBoolean canceled = new AtomicBoolean();
        cancelDownload = canceled;
        AlertDialog progress = new AlertDialog.Builder(this).setTitle(R.string.update_downloading)
                .setMessage(R.string.update_downloading_summary)
                .setNegativeButton(R.string.cancel, (dialog, which) -> canceled.set(true))
                .setOnCancelListener(dialog -> canceled.set(true)).show();
        Context app = getApplicationContext();
        new Thread(() -> {
            int session = -1;
            try {
                session = ApkUpdater.prepare(app, release, canceled);
            } catch (java.io.IOException | RuntimeException failure) {
                if (!canceled.get()) android.util.Log.w("ApkUpdater", "Update preparation failed", failure);
            }
            int result = session;
            runOnUiThread(() -> {
                cancelDownload = null;
                if (canceled.get() || isFinishing() || isDestroyed()) {
                    if (result >= 0) ApkUpdater.abandon(app, result);
                    return;
                }
                progress.dismiss();
                if (result < 0) {
                    Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show();
                    return;
                }
                preparedInstall = result;
                if (resumed) installPreparedUpdate();
            });
        }, "rotation-apk-download").start();
    }

    private void installPreparedUpdate() {
        int session = preparedInstall;
        preparedInstall = -1;
        try {
            ApkUpdater.install(this, session);
        } catch (java.io.IOException | RuntimeException failure) {
            ApkUpdater.abandon(this, session);
            Toast.makeText(this, R.string.update_install_failed, Toast.LENGTH_LONG).show();
        }
    }

    private void openRelease(String url) {
        openSettings(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private void openApps() {
        LinearLayout pane = column();
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint(getString(R.string.search_apps));
        search.setContentDescription(getString(R.string.search_apps));
        pane.addView(search);
        ListView list = new ListView(this);
        pane.addView(list, new LinearLayout.LayoutParams(-1, dp(310)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.app_rules_title))
                .setView(pane).setNegativeButton(getString(R.string.done), null).create();
        dialog.show();
        Thread query = new Thread(() -> {
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            Set<String> seen = new HashSet<>();
            List<AppEntry> apps = new ArrayList<>();
            for (ResolveInfo result : getPackageManager().queryIntentActivities(launcher, 0)) {
                String name = result.activityInfo.packageName;
                if (!name.equals(getPackageName()) && seen.add(name)) {
                    apps.add(new AppEntry(name, result.loadLabel(getPackageManager()).toString(),
                            isGame(result.activityInfo.applicationInfo)));
                }
            }
            Collator order = Collator.getInstance();
            apps.sort(Comparator.comparing(app -> app.label, order));
            runOnUiThread(() -> {
                if (dialog.isShowing() && !isDestroyed()) bindAppList(apps, list, search);
            });
        }, "rotation-app-list");
        query.start();
    }

    private void bindAppList(List<AppEntry> apps, ListView list, EditText search) {
        List<AppEntry> visible = new ArrayList<>();
        ArrayAdapter<String> labels = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        list.setAdapter(labels);
        Runnable filter = () -> {
            String term = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            visible.clear();
            labels.setNotifyOnChange(false);
            labels.clear();
            for (AppEntry app : apps) {
                if (app.label.toLowerCase(Locale.ROOT).contains(term) || app.packageName.contains(term)) {
                    visible.add(app);
                    Mode selected = storedMode(preferences, app.packageName);
                    labels.add(app.label + " · " + (selected == null ? defaultLabel(app) : getString(selected.label)));
                }
            }
            labels.notifyDataSetChanged();
        };
        filter.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter.run(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        list.setOnItemClickListener((parent, view, index, id) -> {
            AppEntry app = visible.get(index);
            Mode[] modes = Mode.values();
            String[] names = new String[modes.length + 1];
            names[0] = defaultLabel(app);
            for (int i = 0; i < modes.length; i++) names[i + 1] = getString(modes[i].label);
            Mode selected = storedMode(preferences, app.packageName);
            choose(app.label, names, selected == null ? 0 : selected.ordinal() + 1, choice -> {
                setMode(preferences, app.packageName, choice == 0 ? null : modes[choice - 1]);
                filter.run();
            });
        });
    }

    private String defaultLabel(AppEntry app) {
        return getString(app.game ? R.string.default_game_rule : R.string.default_app_rule,
                getString(automaticMode(app.game).label));
    }

    private static final class AppEntry {
        final String packageName;
        final String label;
        final boolean game;
        AppEntry(String packageName, String label, boolean game) {
            this.packageName = packageName;
            this.label = label;
            this.game = game;
        }

    }

    private void colorOption(LinearLayout parent, String label, String key, int defaultColor) {
        TextView value = row(parent, label, hex(preferences.getInt(key, defaultColor)));
        ((View) value.getParent().getParent()).setOnClickListener(v -> choose(label,
                getResources().getStringArray(R.array.palette_names),
                selectedPaletteIndex(preferences.getInt(key, defaultColor)), index -> {
            if (index < PALETTE.length) {
                preferences.edit().putInt(key, PALETTE[index]).apply();
                value.setText(hex(PALETTE[index]));
                return;
            }
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint("#RRGGBB");
            input.setText(value.getText());
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle(label).setView(input)
                    .setPositiveButton(getString(R.string.save), null).setNegativeButton(getString(R.string.cancel), null).create();
            dialog.setOnShowListener(shown -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                String color = input.getText().toString().trim();
                if (!color.matches("#?[0-9a-fA-F]{6}")) {
                    input.setError(getString(R.string.invalid_hex));
                    return;
                }
                int rgb = Color.parseColor(color.startsWith("#") ? color : "#" + color);
                preferences.edit().putInt(key, rgb).apply();
                value.setText(hex(rgb));
                dialog.dismiss();
            }));
            dialog.show();
        }));
    }

    private int selectedPaletteIndex(int color) {
        for (int i = 0; i < PALETTE.length; i++) {
            if ((PALETTE[i] & 0xffffff) == (color & 0xffffff)) return i;
        }
        return PALETTE.length;
    }

    private String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xffffff);
    }

    private int durationIndex() {
        int setting = preferences.getInt(DURATION, 5);
        for (int i = 0; i < DURATIONS_SECONDS.length; i++) if (DURATIONS_SECONDS[i] == setting) return i;
        return 2;
    }

    private String durationLabel() {
        return getResources().getStringArray(R.array.durations)[durationIndex()];
    }

    private TextView choice(LinearLayout card, String name, String[] options, String key, int def) {
        TextView value = row(card, name, options[number(preferences, key, def, options.length - 1)]);
        ((View) value.getParent().getParent()).setOnClickListener(v ->
                choose(name, options, number(preferences, key, def, options.length - 1), index -> {
                    preferences.edit().putInt(key, index).apply();
                    value.setText(options[index]);
                }));
        return value;
    }

    private void choose(String title, String[] options, int selected, IntConsumer consumer) {
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options, selected, (dialog, index) -> {
                    dialog.dismiss();
                    consumer.accept(index);
                }).setNegativeButton(getString(R.string.cancel), null).show();
    }

    private Switch toggle(LinearLayout parent, String title, String summary, String key, boolean def) {
        Switch control = switchRow(parent, title, summary);
        control.setChecked(preferences.getBoolean(key, def));
        control.setOnCheckedChangeListener((button, checked) -> preferences.edit().putBoolean(key, checked).apply());
        return control;
    }

    private Switch switchRow(LinearLayout parent, String title, String summary) {
        LinearLayout row = horizontalRow();
        LinearLayout words = column();
        words.addView(text(title, 15, ink, true));
        if (summary != null) add(words, text(summary, 13, muted, false), 3);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        Switch control = new Switch(this);
        control.setContentDescription(title);
        control.setMinHeight(dp(48));
        row.addView(control);
        parent.addView(row);
        separator(parent);
        return control;
    }

    private TextView row(LinearLayout box, String label, String detail) {
        LinearLayout row = horizontalRow();
        LinearLayout words = column();
        words.addView(text(label, 15, ink, true));
        TextView value = text(detail, 13, muted, false);
        add(words, value, 3);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        String chevron = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                ? "‹" : "›";
        TextView next = text(chevron, 25, accent, false);
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(next);
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);
        row.setFocusable(true);
        box.addView(row);
        separator(box);
        return value;
    }

    private LinearLayout horizontalRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(15), dp(6), dp(15), dp(6));
        row.setMinimumHeight(dp(59));
        return row;
    }

    private void separator(LinearLayout card) {
        View line = new View(this);
        line.setBackgroundColor(stroke);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMarginStart(dp(15));
        params.setMarginEnd(dp(15));
        card.addView(line, params);
    }

    private LinearLayout section(String label) {
        TextView title = text(label, 20, ink, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        add(content, title, 23);
        LinearLayout panel = card();
        add(content, panel, 8);
        return panel;
    }

    private LinearLayout card() {
        LinearLayout panel = column();
        panel.setBackground(rounded(getColor(R.color.card), 14, stroke));
        panel.setClipToOutline(true);
        return panel;
    }

    private GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        if (stroke != 0) background.setStroke(dp(1), stroke);
        return background;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String label, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private Button action(String label) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(ColorStateList.valueOf(accent));
        return button;
    }

    private void add(LinearLayout root, View view, int margin) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(margin);
        root.addView(view, layout);
    }

    private boolean openSettings(String action, boolean usePackage) {
        Intent intent = new Intent(action);
        if (usePackage) intent.setData(Uri.parse("package:" + getPackageName()));
        return openSettings(intent);
    }

    private boolean openSettings(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException exception) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
