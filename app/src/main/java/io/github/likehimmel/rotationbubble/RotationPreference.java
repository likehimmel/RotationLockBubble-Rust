package io.github.likehimmel.rotationbubble;

import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

final class RotationPreference {
    private static final int NONE = -1;
    private final IntSupplier read;
    private final IntPredicate write;
    private int original = NONE;
    private int applied = NONE;

    RotationPreference(IntSupplier read, IntPredicate write) {
        this.read = read;
        this.write = write;
    }

    boolean apply(int rotation, boolean temporary) {
        int current = read.getAsInt();
        if (applied != NONE && current != applied) clear();

        if (rotation != current && !write.test(rotation)) return false;
        if (!temporary) {
            clear();
        } else if (rotation != current) {
            if (original == NONE) original = current;
            applied = rotation;
        }
        return true;
    }

    void release() {
        if (applied != NONE && read.getAsInt() == applied) write.test(original);
        clear();
    }

    private void clear() {
        original = NONE;
        applied = NONE;
    }
}
