package io.github.likehimmel.rotationbubble;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final int NOTIFICATION_PERMISSION = 1;
    private Button overlayPermission;
    private Button settingsPermission;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return insets;
        });

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(26);
        content.addView(title);
        TextView description = new TextView(this);
        description.setText(R.string.description);
        description.setPadding(0, padding / 2, 0, padding / 2);
        description.setTextSize(16);
        content.addView(description);

        overlayPermission = addButton(content, R.string.overlay,
                v -> openPermission(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        settingsPermission = addButton(content, R.string.write_settings,
                v -> openPermission(Settings.ACTION_MANAGE_WRITE_SETTINGS));
        addButton(content, R.string.start, v -> requestStart());
        addButton(content, R.string.stop,
                v -> stopService(new Intent(this, RotationService.class)));
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionButton(overlayPermission, R.string.overlay, Settings.canDrawOverlays(this));
        updatePermissionButton(settingsPermission, R.string.write_settings, Settings.System.canWrite(this));
    }

    private Button addButton(LinearLayout parent, int label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(listener);
        parent.addView(button);
        return button;
    }

    private void updatePermissionButton(Button button, int label, boolean granted) {
        button.setText(granted ? getString(R.string.permission_granted, getString(label)) : getString(label));
    }

    private void openPermission(String action) {
        try {
            startActivity(new Intent(action, Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException exception) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void requestStart() {
        if (!Settings.canDrawOverlays(this) || !Settings.System.canWrite(this)) {
            Toast.makeText(this, R.string.requires_permissions, Toast.LENGTH_LONG).show();
            return;
        }
        if (getSystemService(SensorManager.class).getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) {
            Toast.makeText(this, R.string.no_sensor, Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("notification_requested", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notification_requested", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
            return;
        }
        startMonitoring();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == NOTIFICATION_PERMISSION && results.length > 0) {
            startMonitoring();
        }
    }

    private void startMonitoring() {
        try {
            startForegroundService(new Intent(this, RotationService.class));
        } catch (IllegalStateException | SecurityException exception) {
            Toast.makeText(this, R.string.start_failed, Toast.LENGTH_LONG).show();
        }
    }
}
