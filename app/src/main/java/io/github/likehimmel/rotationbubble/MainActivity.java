package io.github.likehimmel.rotationbubble;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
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
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowInsets;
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

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;

import static io.github.likehimmel.rotationbubble.RotationPreferences.*;

public final class MainActivity extends Activity {
    private static final int PAGE = 0xfff7f5ef;
    private static final int INK = 0xff211d35;
    private static final int MUTED = 0xff625d6d;
    private static final int ACCENT = 0xff5450a5;
    private static final int STROKE = 0xffe2dfd7;
    private static final int NOTIFICATIONS = 1;
    private static final long AUTO_UPDATE_INTERVAL_MS = 15 * 60_000;
    private static long lastAutoCheck = -AUTO_UPDATE_INTERVAL_MS;
    private static final int WAITING_FOR_OVERLAY = 1;
    private static final int WAITING_FOR_ROTATION_SETTINGS = 2;
    private static final String[] POSITIONS = {
        "Kiri atas", "Tengah atas", "Kanan atas", "Kiri tengah", "Tengah",
        "Kanan tengah", "Kiri bawah", "Tengah bawah", "Kanan bawah", "Posisi khusus", "Bawaan adaptif"
    };
    private static final String[] ICONS = {"Busur", "Ponsel", "Busur kotak"};
    private static final String[] THEMES = {"Solid", "Kaca"};
    private static final String[] LEVELS = {"Rendah", "Sedang", "Tinggi"};
    private static final int[] TIMES = {2, 3, 5, 8, 10, 0};
    private static final String[] DURATIONS = {"2 detik", "3 detik", "5 detik", "8 detik", "10 detik", "Sampai posisi berubah"};
    private static final String[] PALETTE_NAMES = {"Nila", "Putih", "Arang", "Teal", "Koral", "Kuning", "Warna hex…"};
    private static final int[] PALETTE = {0xff5450a5, 0xfff9f6ff, 0xff211d3b, 0xff147a74, 0xffbc5244, 0xffffca66};

    private SharedPreferences preferences;
    private FrameLayout root;
    private LinearLayout content;
    private TextView serviceStatus;
    private TextView permissionLink;
    private TextView rotationPermissionLink;
    private Switch serviceSwitch;
    private Switch notificationVisibility;
    private BubbleIcon sample;
    private BubbleIcon floatingPreview;
    private boolean syncingSwitch;
    private boolean holdingPreview;
    private boolean resumed;
    private boolean checkingUpdate;
    private boolean manualUpdateRequested;
    private boolean pendingManualUpdate;
    private GitHubUpdates.Release pendingUpdate;
    private int pendingServicePermission;
    private final Runnable clearPreview = this::removePreview;
    private final Runnable syncCallback = this::syncServiceStatus;
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (store, key) -> {
        if (ENABLED.equals(key)) syncServiceStatus();
        refreshPreview();
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = RotationPreferences.open(this);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        pendingServicePermission = state == null ? 0 : state.getInt("pendingServicePermission");
        root = new FrameLayout(this);
        root.setBackgroundColor(PAGE);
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
            }
            return insets;
        });
        setContentView(root);

        TextView title = text("Kontrol rotasi", 34, INK, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        add(content, title, 0);
        addServiceControls();
        addPreview();
        addAppearance();
        addBehavior();
        addAppRules();
        addServiceOptions();
        LinearLayout updates = section("Pembaruan");
        TextView update = row(updates, "Cek update", "Versi " + BuildConfig.VERSION_NAME);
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
        if ((returnedPermission == WAITING_FOR_OVERLAY && allowed)
                || (returnedPermission == WAITING_FOR_ROTATION_SETTINGS && canWrite)) {
            requestStart();
        } else if (pendingUpdate != null) {
            GitHubUpdates.Release release = pendingUpdate;
            pendingUpdate = null;
            if (pendingManualUpdate || preferences.getBoolean(UPDATE_PROMPTS, true)) showUpdate(release);
            pendingManualUpdate = false;
        } else if (preferences.getBoolean(UPDATE_PROMPTS, true)
                && SystemClock.elapsedRealtime() - lastAutoCheck >= AUTO_UPDATE_INTERVAL_MS) {
            lastAutoCheck = SystemClock.elapsedRealtime();
            checkUpdate(false);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("pendingServicePermission", pendingServicePermission);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onStop() {
        preferences.unregisterOnSharedPreferenceChangeListener(changes);
        RotationService.stopObservingState(syncCallback);
        removePreview();
        super.onStop();
    }

    private void addServiceControls() {
        LinearLayout controls = card();
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(15), dp(11), dp(11), dp(11));
        LinearLayout words = column();
        words.addView(text("Layanan rotasi", 17, INK, true));
        serviceStatus = text("Nonaktif", 13, MUTED, false);
        add(words, serviceStatus, 2);
        header.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        serviceSwitch = new Switch(this);
        serviceSwitch.setContentDescription("Layanan rotasi");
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
        permissionLink = action("Berikan izin overlay");
        permissionLink.setOnClickListener(v -> openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true));
        controls.addView(permissionLink);
        rotationPermissionLink = action(getString(R.string.rotation_permission));
        rotationPermissionLink.setOnClickListener(v -> explainRotationPermission(false));
        controls.addView(rotationPermissionLink);
        add(content, controls, 16);
    }

    private void syncServiceStatus() {
        if (serviceSwitch == null) return;
        boolean enabled = RotationService.isRunning() && preferences.getBoolean(ENABLED, false);
        syncingSwitch = true;
        serviceSwitch.setChecked(enabled);
        syncingSwitch = false;
        serviceStatus.setText(enabled ? R.string.service_active : R.string.service_inactive);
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
                .setNegativeButton("Nanti", null)
                .setPositiveButton("Buka setelan", (dialog, which) -> {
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
        try {
            startForegroundService(new Intent(this, RotationService.class));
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
        block.setBackground(rounded(0xffe8e2fa, 17, 0));
        LinearLayout words = column();
        words.addView(text("Pratinjau tombol", 19, INK, true));
        add(words, text("Ketuk atau tahan untuk melihat posisinya.", 13, MUTED, false), 3);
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
        if (floatingPreview != null) {
            floatingPreview.setLayoutParams(previewPosition());
            floatingPreview.appearance(preferences, 1);
        }
    }

    private FrameLayout.LayoutParams previewPosition() {
        int size = dp(preferences.getInt(SIZE, 52));
        if (!preferences.contains(POSITION)) {
            boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            return new FrameLayout.LayoutParams(size, size, landscape ? Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
                    : Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        }
        int rotation = Build.VERSION.SDK_INT >= 30 && getDisplay() != null
                ? getDisplay().getRotation() : getWindowManager().getDefaultDisplay().getRotation();
        PointF relative = positionFor(preferences, rotation);
        int availableWidth = root.getWidth() - root.getPaddingLeft() - root.getPaddingRight();
        int availableHeight = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom();
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT);
        layout.leftMargin = dp(12) + Math.round(Math.max(0, availableWidth - size - dp(24)) * relative.x);
        layout.topMargin = dp(12) + Math.round(Math.max(0, availableHeight - size - dp(24)) * relative.y);
        return layout;
    }

    private void showPreview(boolean held) {
        if (floatingPreview != null) root.removeView(floatingPreview);
        root.removeCallbacks(clearPreview);
        floatingPreview = new BubbleIcon(this);
        floatingPreview.appearance(preferences, 1);
        floatingPreview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(floatingPreview, previewPosition());
        if (!held) root.postDelayed(clearPreview, 2600);
    }

    private void removePreview() {
        holdingPreview = false;
        root.removeCallbacks(clearPreview);
        if (floatingPreview != null) {
            root.removeView(floatingPreview);
            floatingPreview = null;
        }
    }

    private void addAppearance() {
        LinearLayout customization = section("Tampilan tombol");
        choice(customization, "Tema tombol", THEMES, THEME, 0);
        TextView glass = row(customization, "Efek Kaca", "Blur, efek lensa, dan opasitas");
        ((View) glass.getParent().getParent()).setOnClickListener(v -> showGlassOptions());
        colorOption(customization, "Warna tombol", BACKGROUND, DEFAULT_BACKGROUND);
        colorOption(customization, "Warna ikon", FOREGROUND, DEFAULT_FOREGROUND);
        choice(customization, "Bentuk ikon", ICONS, ICON, 0);
        TextView position = row(customization, "Posisi", POSITIONS[preferences.getInt(POSITION, ADAPTIVE_POSITION)]);
        ((View) position.getParent().getParent()).setOnClickListener(v -> choose("Posisi tombol", POSITIONS,
                preferences.getInt(POSITION, ADAPTIVE_POSITION), index -> {
                    if (index == CUSTOM_POSITION) {
                        customPosition(position);
                    } else if (index == ADAPTIVE_POSITION) {
                        preferences.edit().remove(POSITION).apply();
                        position.setText(POSITIONS[index]);
                    } else {
                        preferences.edit().putInt(POSITION, index).apply();
                        position.setText(POSITIONS[index]);
                    }
                }));

        LinearLayout sizePanel = column();
        sizePanel.setPadding(dp(15), dp(9), dp(15), dp(10));
        TextView size = text("", 15, INK, true);
        SeekBar slider = new SeekBar(this);
        slider.setMax(56);
        slider.setContentDescription("Ukuran tombol");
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

    private void showGlassOptions() {
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(8), dp(20), dp(8));
        panel.addView(text("Blur latar tersedia di Android 12 ke atas pada perangkat yang mendukungnya.",
                13, MUTED, false));
        SeekBar blur = effectSlider(panel, "Blur latar", 40, preferences.getInt(GLASS_BLUR, DEFAULT_BLUR_DP), " dp");
        SeekBar lens = effectSlider(panel, "Efek lensa", 100, preferences.getInt(GLASS_LENS, DEFAULT_LENS), "%");
        SeekBar tint = effectSlider(panel, "Opasitas warna", 100, preferences.getInt(GLASS_TINT, DEFAULT_TINT), "%");
        new AlertDialog.Builder(this).setTitle("Efek Kaca").setView(panel)
                .setNegativeButton("Batal", null).setPositiveButton("Simpan", (dialog, which) ->
                        preferences.edit().putInt(GLASS_BLUR, blur.getProgress()).putInt(GLASS_LENS, lens.getProgress())
                                .putInt(GLASS_TINT, tint.getProgress()).apply()).show();
    }

    private SeekBar effectSlider(LinearLayout panel, String label, int max, int value, String unit) {
        TextView amount = text(label, 14, INK, false);
        add(panel, amount, 9);
        SeekBar slider = new SeekBar(this);
        slider.setMax(max);
        slider.setProgress(value);
        slider.setContentDescription(label);
        amount.setText(String.format(Locale.ROOT, "%s · %d%s", label, value, unit));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                amount.setText(String.format(Locale.ROOT, "%s · %d%s", label, progress, unit));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        panel.addView(slider);
        return slider;
    }

    private void customPosition(TextView status) {
        LinearLayout panel = column();
        panel.setPadding(dp(20), dp(10), dp(20), 0);
        FrameLayout preview = new FrameLayout(this);
        preview.setBackground(rounded(0xffe8e2fa, 12, 0));
        panel.addView(preview, new LinearLayout.LayoutParams(-1, dp(154)));
        BubbleIcon marker = new BubbleIcon(this);
        marker.appearance(preferences, 1);
        preview.addView(marker, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.LEFT));

        PointF initial = positionFor(preferences, Surface.ROTATION_0);
        SeekBar across = coordinateSlider(panel, "Kiri ke kanan", initial.x);
        SeekBar down = coordinateSlider(panel, "Atas ke bawah", initial.y);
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
        new AlertDialog.Builder(this).setTitle("Posisi khusus").setView(panel)
                .setNegativeButton("Batal", null).setPositiveButton("Simpan", (dialog, which) -> {
                    preferences.edit().putInt(POSITION, CUSTOM_POSITION)
                            .putInt(POSITION_X, across.getProgress()).putInt(POSITION_Y, down.getProgress()).apply();
                    status.setText(POSITIONS[CUSTOM_POSITION]);
                }).show();
    }

    private SeekBar coordinateSlider(LinearLayout panel, String label, float fraction) {
        add(panel, text(label, 14, INK, false), 9);
        SeekBar slider = new SeekBar(this);
        slider.setMax(100);
        slider.setProgress(Math.round(fraction * 100));
        slider.setContentDescription(label);
        panel.addView(slider);
        return slider;
    }

    private void addBehavior() {
        LinearLayout behavior = section("Perilaku rotasi");
        toggle(behavior, "Kembali ke potret otomatis", "Saat perangkat ditegakkan setelah posisi lanskap.",
                PORTRAIT_AUTO, false);
        toggle(behavior, "Potret setelah dikunci", "Kembali ke potret saat layar dibuka lagi.",
                PORTRAIT_LOCK, false);
        choice(behavior, "Sensitivitas", LEVELS, SENSITIVITY, 1);
        TextView duration = row(behavior, "Durasi tampil", durationLabel());
        ((View) duration.getParent().getParent()).setOnClickListener(v -> choose("Durasi tampil", DURATIONS,
                durationIndex(), index -> {
                    preferences.edit().putInt(DURATION, TIMES[index]).apply();
                    duration.setText(DURATIONS[index]);
                }));
        toggle(behavior, "Getaran saat mengetuk", null, VIBRATE, false);
        toggle(behavior, "Di belakang keyboard", "Keyboard bisa menutupi tombol saat mengetik.",
                BEHIND_KEYBOARD, true);
    }

    private void addAppRules() {
        LinearLayout rules = section("Aturan per aplikasi");
        Switch enableRules = toggle(rules, "Gunakan aturan per aplikasi",
                "Game dijeda secara bawaan. Beri Akses penggunaan untuk mengenali aplikasi aktif.", RULES_ENABLED, false);
        enableRules.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(RULES_ENABLED, checked).apply();
            if (checked && !ForegroundAppTracker.canReadUsage(this)) {
                new AlertDialog.Builder(this).setTitle(R.string.app_rules)
                        .setMessage(R.string.usage_access_explanation)
                        .setNegativeButton("Nanti", null)
                        .setPositiveButton("Buka Akses penggunaan", (dialog, which) ->
                                openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false)).show();
            }
        });
        TextView detail = row(rules, "Pilih aplikasi", "Saran, otomatis, potret, lanskap, atau jeda");
        ((View) detail.getParent().getParent()).setOnClickListener(v -> {
            if (ForegroundAppTracker.canReadUsage(this)) {
                enableRules.setChecked(true);
                openApps();
            } else {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.app_rules)
                        .setMessage(R.string.usage_access_explanation)
                        .setNegativeButton("Batal", null)
                        .setNeutralButton("Atur dulu", (dialog, which) -> openApps())
                        .setPositiveButton("Buka Akses penggunaan", (dialog, which) ->
                                openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS, false))
                        .show();
            }
        });
    }

    private void addServiceOptions() {
        LinearLayout service = section("Layanan");
        toggle(service, "Mulai setelah restart", null, START_AT_BOOT, false);
        RotationService.ensureNotificationChannel(this);
        notificationVisibility = switchRow(service, "Tampilkan pemantauan rotasi",
                "Atur visibilitas status di setelan notifikasi Android.");
        notificationVisibility.setOnClickListener(view -> {
            syncNotificationVisibility();
            NotificationManager manager = getSystemService(NotificationManager.class);
            Intent intent = new Intent(manager.areNotificationsEnabled()
                    ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, RotationService.CHANNEL);
            openSettings(intent);
        });
        toggle(service, "Tombol Hentikan di notifikasi", null, NOTIFICATION_SHORTCUT, true);
    }

    private void syncNotificationVisibility() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(RotationService.CHANNEL);
        notificationVisibility.setChecked(manager.areNotificationsEnabled()
                && channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private void showUpdateSettings() {
        LinearLayout settings = column();
        settings.setPadding(dp(12), dp(10), dp(12), 0);
        toggle(settings, "Tampilkan pemberitahuan update", "Periksa versi GitHub saat aplikasi dibuka.",
                UPDATE_PROMPTS, true);
        new AlertDialog.Builder(this).setTitle("Cek update")
                .setView(settings)
                .setNeutralButton("Rilis GitHub", (dialog, which) -> openRelease(GitHubUpdates.RELEASES_URL + "/latest"))
                .setNegativeButton("Tutup", null)
                .setPositiveButton("Cek sekarang", (dialog, which) -> checkUpdate(true)).show();
    }

    private void checkUpdate(boolean manual) {
        manualUpdateRequested |= manual;
        if (checkingUpdate) {
            if (manual) Toast.makeText(this, "Sedang memeriksa GitHub…", Toast.LENGTH_SHORT).show();
            return;
        }
        checkingUpdate = true;
        if (manual) Toast.makeText(this, "Memeriksa rilis GitHub…", Toast.LENGTH_SHORT).show();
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
        if (release == null || !GitHubUpdates.isNewer(release.tag, BuildConfig.VERSION_NAME)) {
            if (manual && resumed) {
                String message = release == null ? "GitHub belum bisa dihubungi." : "Aplikasi sudah versi terbaru.";
                new AlertDialog.Builder(this).setTitle("Cek update").setMessage(message)
                        .setPositiveButton("Tutup", null)
                        .setNeutralButton("Rilis GitHub", (dialog, which) -> openRelease(GitHubUpdates.RELEASES_URL + "/latest"))
                        .show();
            }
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
        LinearLayout panel = column();
        panel.setPadding(dp(22), dp(8), dp(22), 0);
        TextView print = text(release.notes.isEmpty() ? "Lihat catatan versi ini di GitHub." : release.notes,
                14, INK, false);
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
        CheckBox suppress = new CheckBox(this);
        suppress.setText("Jangan tampilkan pemberitahuan otomatis lagi");
        add(panel, suppress, 8);
        new AlertDialog.Builder(this).setTitle("Pembaruan " + release.tag)
                .setView(panel)
                .setNegativeButton("Nanti", (dialog, which) -> {
                    if (suppress.isChecked()) preferences.edit().putBoolean(UPDATE_PROMPTS, false).apply();
                })
                .setPositiveButton("Update sekarang", (dialog, which) -> openRelease(release.pageUrl()))
                .show();
    }

    private void openRelease(String url) {
        openSettings(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private void openApps() {
        LinearLayout pane = column();
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("Cari aplikasi");
        search.setContentDescription("Cari aplikasi");
        pane.addView(search);
        ListView list = new ListView(this);
        pane.addView(list, new LinearLayout.LayoutParams(-1, dp(310)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Aturan aplikasi")
                .setView(pane).setNegativeButton("Selesai", null).create();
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
                    labels.add(app.label + " · " + (selected == null ? app.defaultLabel() : selected.label));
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
            names[0] = app.defaultLabel();
            for (int i = 0; i < modes.length; i++) names[i + 1] = modes[i].label;
            Mode selected = storedMode(preferences, app.packageName);
            choose(app.label, names, selected == null ? 0 : selected.ordinal() + 1, choice -> {
                setMode(preferences, app.packageName, choice == 0 ? null : modes[choice - 1]);
                filter.run();
            });
        });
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

        String defaultLabel() {
            return "Bawaan · " + automaticMode(game).label + (game ? " (game)" : "");
        }
    }

    private void colorOption(LinearLayout parent, String label, String key, int defaultColor) {
        TextView value = row(parent, label, hex(preferences.getInt(key, defaultColor)));
        ((View) value.getParent().getParent()).setOnClickListener(v -> choose(label, PALETTE_NAMES, -1, index -> {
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
                    .setPositiveButton("Simpan", null).setNegativeButton("Batal", null).create();
            dialog.setOnShowListener(shown -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                String color = input.getText().toString().trim();
                if (!color.matches("#?[0-9a-fA-F]{6}")) {
                    input.setError("Masukkan enam digit hex");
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

    private String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xffffff);
    }

    private int durationIndex() {
        int setting = preferences.getInt(DURATION, 5);
        for (int i = 0; i < TIMES.length; i++) if (TIMES[i] == setting) return i;
        return 2;
    }

    private String durationLabel() {
        return DURATIONS[durationIndex()];
    }

    private void choice(LinearLayout card, String name, String[] options, String key, int def) {
        TextView value = row(card, name, options[preferences.getInt(key, def)]);
        ((View) value.getParent().getParent()).setOnClickListener(v ->
                choose(name, options, preferences.getInt(key, def), index -> {
                    preferences.edit().putInt(key, index).apply();
                    value.setText(options[index]);
                }));
    }

    private void choose(String title, String[] options, int selected, IntConsumer consumer) {
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options, selected, (dialog, index) -> {
                    dialog.dismiss();
                    consumer.accept(index);
                }).setNegativeButton("Batal", null).show();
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
        words.addView(text(title, 15, INK, true));
        if (summary != null) add(words, text(summary, 13, MUTED, false), 3);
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
        words.addView(text(label, 15, INK, true));
        TextView value = text(detail, 13, MUTED, false);
        add(words, value, 3);
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        TextView next = text("›", 25, ACCENT, false);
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
        line.setBackgroundColor(STROKE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMarginStart(dp(15));
        params.setMarginEnd(dp(15));
        card.addView(line, params);
    }

    private LinearLayout section(String label) {
        TextView title = text(label, 20, INK, true);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        add(content, title, 23);
        LinearLayout panel = card();
        add(content, panel, 8);
        return panel;
    }

    private LinearLayout card() {
        LinearLayout panel = column();
        panel.setBackground(rounded(0xfffffefb, 14, STROKE));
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
        button.setTextColor(ColorStateList.valueOf(ACCENT));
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
