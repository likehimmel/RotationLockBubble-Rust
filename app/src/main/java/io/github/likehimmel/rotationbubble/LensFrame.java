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
        int width = image.getWidth();
        int height = image.getHeight();
        Image.Plane plane = image.getPlanes()[0];
        int packedStride = width * Integer.BYTES;
        int stride = plane.getRowStride();
        ByteBuffer source = plane.getBuffer().slice();
        if (plane.getPixelStride() != Integer.BYTES || stride < packedStride
                || source.remaining() < (height - 1) * stride + packedStride) return null;
        ByteBuffer pixels = source;
        if (stride != packedStride) {
            pixels = ByteBuffer.allocate(packedStride * height);
            for (int y = 0; y < height; y++) {
                source.position(y * stride);
                source.limit(y * stride + packedStride);
                pixels.put(source);
                source.limit(source.capacity());
            }
            pixels.flip();
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(pixels);
        return new LensFrame(bitmap, screenWidth, screenHeight, rotation);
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
        boolean visible = false;
        for (int row = 1; row <= 4; row++) {
            for (int col = 1; col <= 4; col++) {
                visible |= (bitmap.getPixel(left + (right - left) * col / 5,
                        top + (bottom - top) * row / 5) & 0x00fcfcfc) != 0;
            }
        }
        if (!visible) return null;
        Bitmap crop = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top);
        return crop == bitmap ? bitmap.copy(Bitmap.Config.ARGB_8888, false) : crop;
    }

    void recycle() {
        bitmap.recycle();
    }
}
