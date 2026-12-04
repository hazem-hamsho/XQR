package com.secureqr.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class ThermalLabelRasterTest {
    @Test public void messageUsesWholeDotsAndRetainsQuietZoneOnB21Canvas() {
        boolean[][] modules = QrSymbol.encode(PqcQrTest.MESSAGE);
        ThermalLabelRaster raster = ThermalLabelRaster.render(modules, 384, 384);
        assertEquals(2, raster.dotsPerModule);
        assertEquals(31, raster.offsetX);
        assertEquals(31, raster.offsetY);
        assertEquals(384 * 384, raster.pixels.length);
        for (int y = 0; y < 384; y++) {
            for (int x = 0; x < 384; x++) {
                boolean inside = x >= 31 && x < 353 && y >= 31 && y < 353;
                boolean dark = inside && modules[(y - 31) / 2][(x - 31) / 2];
                assertEquals(dark ? 0xFF000000 : 0xFFFFFFFF, raster.pixels[y * 384 + x]);
            }
        }
        assertEquals(PqcQrTest.MESSAGE, QrSymbol.decodePixels(raster.pixels, 384, 384));
    }

    @Test public void refusesMessageOnThirtyMillimeterCanvas() {
        // 30 mm at 203 dpi is at most 240 dots: fewer than two dots per module.
        assertThrows(IllegalArgumentException.class,
                () -> ThermalLabelRaster.render(QrSymbol.encode(PqcQrTest.MESSAGE), 240, 240));
        assertThrows(IllegalArgumentException.class,
                () -> ThermalLabelRaster.render(QrSymbol.encode(PqcQrTest.MESSAGE), 384, 321));
    }

    @Test public void smallerEnrollmentGridFitsThirtyMillimeterCanvas() {
        String code = OrganizationEnrollment.encrypt("Org", PqcQr.generateRecipientKeys().privateKeyBytes(),
                "enrollment password".toCharArray());
        boolean[][] modules = QrSymbol.encode(code);
        ThermalLabelRaster raster = ThermalLabelRaster.render(modules, 240, 240);
        assertEquals(3, raster.dotsPerModule);
        assertEquals(22, raster.offsetX);
        assertEquals(0xFF000000, raster.pixels[34 * 240 + 34]);
        assertEquals(0xFFFFFFFF, raster.pixels[33 * 240 + 34]);
        assertEquals(code, QrSymbol.decodePixels(raster.pixels, 240, 240));
    }

    @Test public void binaryMessageFitsFortyMillimeterCanvasWithTwoDotsPerModule() {
        boolean[][] modules = QrSymbol.encodeForLabel(PqcQrTest.MESSAGE);
        ThermalLabelRaster raster = ThermalLabelRaster.render(modules, 320, 320);
        assertEquals(2, raster.dotsPerModule);
        assertEquals(7, raster.offsetX);
        assertEquals(PqcQrTest.MESSAGE, QrSymbol.decodePixels(raster.pixels, 320, 320));
        assertThrows(IllegalArgumentException.class, () -> ThermalLabelRaster.render(modules, 240, 240));
    }

    @Test public void extractsOriginalEightDotBitmapWithoutChangingPayload() {
        boolean[][] modules = QrSymbol.encode(PqcQrTest.MESSAGE);
        int side = modules.length * 8;
        int[] source = sourcePixels(modules);
        ThermalLabelRaster raster = ThermalLabelRaster.fromScaledArgb(source, side, 8, 384, 384);
        assertEquals(PqcQrTest.MESSAGE, QrSymbol.decodePixels(raster.pixels, 384, 384));
        source[0] = 0xFF777777;
        assertThrows(IllegalArgumentException.class,
                () -> ThermalLabelRaster.fromScaledArgb(source, side, 8, 384, 384));
    }

    @Test public void refusesResampledOrCroppedSource() {
        boolean[][] modules = new boolean[65][65];
        modules[4][4] = true;
        int[] source = sourcePixels(modules);
        source[32 * 520 + 33] = 0xFFFFFFFF;
        assertThrows(IllegalArgumentException.class,
                () -> ThermalLabelRaster.fromScaledArgb(source, 520, 8, 384, 384));
        modules[0][0] = true;
        assertThrows(IllegalArgumentException.class, () -> ThermalLabelRaster.render(modules, 384, 384));
        assertThrows(IllegalArgumentException.class, () -> ThermalLabelRaster.render(new boolean[1][1], 384, 384));
    }

    private static int[] sourcePixels(boolean[][] modules) {
        int side = modules.length * 8;
        int[] pixels = new int[side * side];
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            pixels[y * side + x] = modules[y / 8][x / 8] ? 0xFF000000 : 0xFFFFFFFF;
        }
        return pixels;
    }
}
