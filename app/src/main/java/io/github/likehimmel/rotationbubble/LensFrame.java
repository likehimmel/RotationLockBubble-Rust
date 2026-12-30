package io.github.likehimmel.rotationbubble;

import android.graphics.Bitmap;
import android.media.Image;

import java.nio.ByteBuffer;

final class LensFrame {
    final int rotation;
    private final Bitmap bitmap;
    private final int screenWidth;
    private final int screenHeight;

    private LensFrame(Bitmap bitmap, int screenWidth, int screenHeight, int rotation) {
        this.bitmap = bitmap;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.rotation = rotation;
    }

    static LensFrame fromImage(Image image, int screenWidth, int screenHeight, int rotation) {
        Bitmap bitmap = read(image, 0, 0, image.getWidth(), image.getHeight());
        return bitmap == null ? null : new LensFrame(bitmap, screenWidth, screenHeight, rotation);
    }

    static Bitmap cropImage(Image image, int screenWidth, int screenHeight, int x, int y, int width, int height) {
        int bufferWidth = image.getWidth();
        int bufferHeight = image.getHeight();
        if (x < 0 || y < 0 || width <= 0 || height <= 0 || x + width > screenWidth || y + height > screenHeight) {
            return null;
        }
        int left = x * bufferWidth / screenWidth;
        int top = y * bufferHeight / screenHeight;
        int right = (int) Math.ceil((x + width) * (double) bufferWidth / screenWidth);
        int bottom = (int) Math.ceil((y + height) * (double) bufferHeight / screenHeight);
        Bitmap patch = read(image, left, top, right - left, bottom - top);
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
        if (x < 0 || y < 0 || x + width > screenWidth || y + height > screenHeight) return null;
        int left = x * bitmap.getWidth() / screenWidth;
        int top = y * bitmap.getHeight() / screenHeight;
        int right = Math.min(bitmap.getWidth(),
                (int) Math.ceil((x + width) * (double) bitmap.getWidth() / screenWidth));
        int bottom = Math.min(bitmap.getHeight(),
                (int) Math.ceil((y + height) * (double) bitmap.getHeight() / screenHeight));
        if (right <= left || bottom <= top) return null;
        // A protected or blank region can be black in a projection. Use the normal glass in that case.
        if (!isVisible(bitmap, left, top, right - left, bottom - top)) return null;
        Bitmap crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top);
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
