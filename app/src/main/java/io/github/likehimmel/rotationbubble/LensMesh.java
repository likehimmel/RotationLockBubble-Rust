package io.github.likehimmel.rotationbubble;

final class LensMesh {
    static final int CELLS = 24;
    private static final float MAX_DISPLACEMENT = 0.7f;
    private final float[] vertices = new float[2 * (CELLS + 1) * (CELLS + 1)];

    float[] fill(float left, float top, float size, float centerX, float centerY, float radius, int depth) {
        float strength = Math.max(-100, Math.min(100, depth)) * MAX_DISPLACEMENT / 100f;
        float radiusSquared = radius * radius;
        int index = 0;
        for (int row = 0; row <= CELLS; row++) {
            float y = top + size * row / CELLS;
            for (int column = 0; column <= CELLS; column++) {
                float x = left + size * column / CELLS;
                float dx = x - centerX;
                float dy = y - centerY;
                // Both displacement and its slope reach zero at the lens rim.
                float profile = Math.max(0, 1f - (dx * dx + dy * dy) / radiusSquared);
                float displacement = strength * profile * profile;
                vertices[index++] = x + dx * displacement;
                vertices[index++] = y + dy * displacement;
            }
        }
        return vertices;
    }
}
