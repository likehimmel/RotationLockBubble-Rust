package io.github.likehimmel.rotationbubble;

final class LensCaptureGeometry {
    private static final int SIZE_TOLERANCE = 2;
    private final int left;
    private final int top;
    private final int width;
    private final int height;

    LensCaptureGeometry(int left, int top, int width, int height) {
        this.left = left;
        this.top = top;
        this.width = width;
        this.height = height;
    }

    static LensCaptureGeometry resolve(int screenWidth, int screenHeight, int captureWidth, int captureHeight,
                                        int[][] insets) {
        if (captureWidth <= 0 || captureHeight <= 0
                || matches(screenWidth, screenHeight, captureWidth, captureHeight)) {
            return new LensCaptureGeometry(0, 0, screenWidth, screenHeight);
        }
        for (int[] inset : insets) {
            int width = screenWidth - inset[0] - inset[2];
            int height = screenHeight - inset[1] - inset[3];
            if (matches(width, height, captureWidth, captureHeight)) {
                return new LensCaptureGeometry(inset[0], inset[1], width, height);
            }
        }
        return null;
    }

    private static boolean matches(int width, int height, int captureWidth, int captureHeight) {
        return width > 0 && height > 0 && Math.abs(width - captureWidth) <= SIZE_TOLERANCE
                && Math.abs(height - captureHeight) <= SIZE_TOLERANCE;
    }

    int[] bufferRegion(int bufferWidth, int bufferHeight, int x, int y, int areaWidth, int areaHeight) {
        if (x < left || y < top || areaWidth <= 0 || areaHeight <= 0
                || x + areaWidth > left + width || y + areaHeight > top + height) return null;
        // MediaProjection fits the captured bounds uniformly into the output and centers the result.
        double scale = Math.min(bufferWidth / (double) width, bufferHeight / (double) height);
        double offsetX = (bufferWidth - width * scale) * 0.5;
        double offsetY = (bufferHeight - height * scale) * 0.5;
        int x1 = Math.max(0, (int) Math.floor(offsetX + (x - left) * scale));
        int y1 = Math.max(0, (int) Math.floor(offsetY + (y - top) * scale));
        int x2 = Math.min(bufferWidth, (int) Math.ceil(offsetX + (x - left + areaWidth) * scale));
        int y2 = Math.min(bufferHeight, (int) Math.ceil(offsetY + (y - top + areaHeight) * scale));
        return x2 > x1 && y2 > y1 ? new int[]{x1, y1, x2 - x1, y2 - y1} : null;
    }
}
