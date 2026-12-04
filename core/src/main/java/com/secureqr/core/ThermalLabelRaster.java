package com.secureqr.core;

import java.util.Arrays;

/** A monochrome, whole-dot QR raster including its complete quiet zone. */
public final class ThermalLabelRaster {
    public final int width;
    public final int height;
    public final int dotsPerModule;
    public final int offsetX;
    public final int offsetY;
    public final int[] pixels;

    private ThermalLabelRaster(int width, int height, int dotsPerModule, int offsetX, int offsetY, int[] pixels) {
        this.width = width;
        this.height = height;
        this.dotsPerModule = dotsPerModule;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.pixels = pixels;
    }

    public static ThermalLabelRaster render(boolean[][] modules, int width, int height) {
        if (modules == null || modules.length < 29 || modules.length > 185
                || (modules.length - 29) % 4 != 0 || width < 1 || height < 1
                || width > 2048 || height > 2048) {
            throw new IllegalArgumentException("Invalid QR raster dimensions");
        }
        int count = modules.length;
        for (int y = 0; y < count; y++) {
            if (modules[y] == null || modules[y].length != count) {
                throw new IllegalArgumentException("QR grid must be square");
            }
            for (int x = 0; x < count; x++) {
                if ((x < 4 || y < 4 || x >= count - 4 || y >= count - 4) && modules[y][x]) {
                    throw new IllegalArgumentException("QR quiet zone must be retained");
                }
            }
        }
        int scale = Math.min(width, height) / count;
        if (scale < 2) throw new IllegalArgumentException("Label requires at least two printer dots per QR module");
        int xOffset = (width - count * scale) / 2;
        int yOffset = (height - count * scale) / 2;
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0xFFFFFFFF);
        for (int y = 0; y < count; y++) {
            for (int x = 0; x < count; x++) {
                if (!modules[y][x]) continue;
                int left = xOffset + x * scale;
                for (int dy = 0; dy < scale; dy++) {
                    int start = (yOffset + y * scale + dy) * width + left;
                    Arrays.fill(pixels, start, start + scale, 0xFF000000);
                }
            }
        }
        return new ThermalLabelRaster(width, height, scale, xOffset, yOffset, pixels);
    }

    public static ThermalLabelRaster fromScaledArgb(int[] source, int sourceSide, int sourceDotsPerModule,
            int width, int height) {
        if (source == null || sourceSide < 1 || sourceSide > 2048 || sourceDotsPerModule < 1
                || sourceDotsPerModule > 64 || sourceSide % sourceDotsPerModule != 0
                || source.length != sourceSide * sourceSide) {
            throw new IllegalArgumentException("Invalid original QR bitmap");
        }
        int count = sourceSide / sourceDotsPerModule;
        boolean[][] modules = new boolean[count][count];
        for (int y = 0; y < sourceSide; y++) {
            for (int x = 0; x < sourceSide; x++) {
                int pixel = source[y * sourceSide + x];
                int expected = source[(y / sourceDotsPerModule * sourceDotsPerModule) * sourceSide
                        + x / sourceDotsPerModule * sourceDotsPerModule];
                if ((pixel != 0xFFFFFFFF && pixel != 0xFF000000) || pixel != expected) {
                    throw new IllegalArgumentException("Use the original unscaled black and white QR bitmap");
                }
                modules[y / sourceDotsPerModule][x / sourceDotsPerModule] = pixel == 0xFF000000;
            }
        }
        return render(modules, width, height);
    }
}
