package io.github.likehimmel.rotationbubble;

final class RotationCore {
    static final int NONE = -1;

    static {
        System.loadLibrary("rotation_core");
    }

    private RotationCore() {}

    static native int detectRotation(int angle, int previous, int sensitivity);
}
