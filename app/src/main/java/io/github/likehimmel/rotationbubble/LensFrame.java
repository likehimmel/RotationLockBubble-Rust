package io.github.likehimmel.rotationbubble;

import android.graphics.Bitmap;
import android.media.Image;

import java.nio.ByteBuffer;

final class LensFrame {
    final int rotation;
    private final Bitmap bitmap;
    private final LensCaptureGeometry geometry;

    private LensFrame(Bitmap bitmap, LensCaptureGeometry geometry, int rotation) {
        this.bitmap = bitmap;
        this.geometry = geometry;
        this.rotation = rotation;
    }

    static LensFrame fromImage(Image image, LensCaptureGeometry geometry, int rotation) {
        Bitmap bitmap = read(image, 0, 0, image.getWidth(), image.getHeight());
        return bitmap == null ? null : new LensFrame(bitmap, geometry, rotation);
    }

    static Bitmap cropImage(Image image, LensCaptureGeometry geometry, int x, int y, int width, int height) {
        int[] crop = geometry.bufferRegion(image.getWidth(), image.getHeight(), x, y, width, height);
        if (crop == null) return null;
        Bitmap patch = read(image, crop[0], crop[1], crop[2], crop[3]);
        if (patch != null && !isVisible(patch, 0, 0, patch.getWidth(), patch.getHeight())) {
            patch.recycle();
            return null;
        }
        return patch;
    }

    private static Bitmap read(Image image, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) return null;
        Image.Plane plane = image.getPlanes()[0];
        int packedStride = width * Integer.BYTES;
        int stride = plane.getRowStride();
        ByteBuffer source = plane.getBuffer().slice();
        if (plane.getPixelStride() != Integer.BYTES || stride < image.getWidth() * Integer.BYTES
                || source.remaining() < (top + height - 1) * stride + left * Integer.BYTES + packedStride) return null;
        ByteBuffer pixels = source;
        if (stride != packedStride || top != 0 || left != 0) {
            pixels = ByteBuffer.allocate(packedStride * height);
            for (int y = 0; y < height; y++) {
                int start = (top + y) * stride + left * Integer.BYTES;
                source.position(start);
                source.limit(start + packedStride);
                pixels.put(source);
                source.limit(source.capacity());
            }
            pixels.flip();
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return bitmap;
    }

    Bitmap crop(int x, int y, int width, int height) {
        int[] region = geometry.bufferRegion(bitmap.getWidth(), bitmap.getHeight(), x, y, width, height);
        if (region == null) return null;
        // A protected or blank region can be black in a projection. Use the normal glass in that case.
        if (!isVisible(bitmap, region[0], region[1], region[2], region[3])) return null;
        Bitmap crop = Bitmap.createBitmap(bitmap, region[0], region[1], region[2], region[3]);
        return crop == bitmap ? bitmap.copy(Bitmap.Config.ARGB_8888, false) : crop;
    }

    private static boolean isVisible(Bitmap bitmap, int left, int top, int width, int height) {
        for (int row = 1; row <= 4; row++) {
            for (int col = 1; col <= 4; col++) {
                if ((bitmap.getPixel(left + width * col / 5, top + height * row / 5) & 0x00fcfcfc) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    void recycle() {
        bitmap.recycle();
    }
}
