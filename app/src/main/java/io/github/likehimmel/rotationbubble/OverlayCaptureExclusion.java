package io.github.likehimmel.rotationbubble;

import android.annotation.TargetApi;
import android.view.SurfaceControl;
import android.view.View;

import java.lang.reflect.Method;

/**
 * Optional own-window exclusion, following the approach documented by LiquidGlassOverlay (MIT).
 * Android's normal access rules apply. If the device withholds these methods, use the still lens.
 */
@TargetApi(31)
final class OverlayCaptureExclusion implements AutoCloseable {
    private final SurfaceControl surface;
    private final Method setter;
    private final boolean reversible;

    private OverlayCaptureExclusion(SurfaceControl surface, Method setter, boolean reversible) {
        this.surface = surface;
        this.setter = setter;
        this.reversible = reversible;
    }

    static OverlayCaptureExclusion tryEnable(View decor) {
        if (!decor.isAttachedToWindow()) return null;
        try {
            Object root = decor.getRootSurfaceControl();
            if (root == null) return null;
            Object control = root.getClass().getMethod("getSurfaceControl").invoke(root);
            if (!(control instanceof SurfaceControl) || !((SurfaceControl) control).isValid()) return null;
            SurfaceControl surface = (SurfaceControl) control;
            for (String name : new String[]{"setSkipCapture", "setSkipScreenshot"}) {
                OverlayCaptureExclusion handle = findSetter(surface, name);
                if (handle != null && handle.set(true)) return handle;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // This ROM does not offer the optional method to the app.
        }
        return null;
    }

    private static OverlayCaptureExclusion findSetter(SurfaceControl surface, String name) {
        try {
            Method setter = SurfaceControl.Transaction.class.getMethod(name, SurfaceControl.class, boolean.class);
            return new OverlayCaptureExclusion(surface, setter, true);
        } catch (NoSuchMethodException absent) {
            try {
                Method setter = SurfaceControl.Transaction.class.getMethod(name, SurfaceControl.class);
                return new OverlayCaptureExclusion(surface, setter, false);
            } catch (NoSuchMethodException missing) {
                return null;
            }
        }
    }

    private boolean set(boolean exclude) {
        if (!surface.isValid()) return false;
        try (SurfaceControl.Transaction change = new SurfaceControl.Transaction()) {
            if (reversible) setter.invoke(change, surface, exclude);
            else setter.invoke(change, surface);
            change.apply();
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    @Override public void close() {
        if (reversible) set(false);
    }
}
