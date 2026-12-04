package com.secureqr.core;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.Collections;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;

/** Encodes Secure QR payloads and reads QR symbols from image buffers. */
public final class QrSymbol {
    // Version 34 is the first level M symbol that fits a 2458-character encrypted payload.
    private static final int MESSAGE_VERSION = 34;
    private static final int LABEL_MESSAGE_VERSION = 32;
    private static final int MESSAGE_FRAME_BYTES = 1536;
    private static final int LABEL_TRANSPORT_BYTES = MESSAGE_FRAME_BYTES + 1;
    private static final int QUIET_ZONE_MODULES = 4;
    private static final int MAX_RASTER_SIDE = 8192;
    private static final int MAX_RASTER_PIXELS = 16 * 1024 * 1024;
    private static final Map<DecodeHintType, ?> DECODE_HINTS = Collections.singletonMap(DecodeHintType.TRY_HARDER, true);
    private static final Map<DecodeHintType, ?> PURE_HINTS = Collections.singletonMap(DecodeHintType.PURE_BARCODE, true);

    private QrSymbol() {}

    /** Returns the unscaled row-major matrix with the quiet zone included. */
    public static boolean[][] encode(String canonicalPayload) {
        boolean message = PqcQr.isCandidate(canonicalPayload);
        if (!message && !PqcQr.isRecipientCode(canonicalPayload)
                && !OrganizationEnrollment.isCandidate(canonicalPayload)) {
            throw new IllegalArgumentException("Invalid Secure QR payload");
        }
        return encodePayload(canonicalPayload, PqcQr1024.isCandidate(canonicalPayload) ? 0 : message ? MESSAGE_VERSION : 0);
    }

    /** Uses binary QR transport for message labels, preserving the complete encrypted frame. */
    public static boolean[][] encodeForLabel(String canonicalPayload) {
        if (!PqcQr.isCandidate(canonicalPayload)) {
            return encode(canonicalPayload);
        }
        int frameBytes = PqcQr1024.isCandidate(canonicalPayload) ? 2016 : MESSAGE_FRAME_BYTES;
        byte[] transport = new byte[frameBytes + 1];
        byte[] frame = SecureQr.decodeBase32(canonicalPayload, frameBytes);
        System.arraycopy(frame, 0, transport, 1, frame.length);
        // The zero transport prefix forces BYTE mode even for an all-alphanumeric frame.
        // ISO-8859-1 preserves every byte; omit CHARACTER_SET so ZXing emits no ECI overhead.
        return encodePayload(new String(transport, StandardCharsets.ISO_8859_1), frameBytes == 2016 ? 0 : LABEL_MESSAGE_VERSION);
    }

    private static boolean[][] encodePayload(String payload, int version) {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        if (version != 0) {
            hints.put(EncodeHintType.QR_VERSION, version);
        }
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, QUIET_ZONE_MODULES);
        try {
            BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints);
            boolean[][] modules = new boolean[matrix.getHeight()][matrix.getWidth()];
            for (int y = 0; y < modules.length; y++) {
                for (int x = 0; x < modules[y].length; x++) {
                    modules[y][x] = matrix.get(x, y);
                }
            }
            return modules;
        } catch (WriterException failure) {
            throw new IllegalStateException("Unable to encode Secure QR symbol", failure);
        }
    }

    /** Reads packed row-major ARGB pixels. Returns null when no QR symbol can be read. */
    public static String decodePixels(int[] argb, int width, int height) {
        if (argb == null || !isBoundedRaster(argb.length, width, height)) {
            return null;
        }
        return decode(new RGBLuminanceSource(width, height, argb));
    }

    /** Reads a packed row-major luminance plane. Returns null when no QR symbol can be read. */
    public static String decodeLuminance(byte[] luminance, int width, int height) {
        if (luminance == null || !isBoundedRaster(luminance.length, width, height)) {
            return null;
        }
        return decode(new PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false));
    }

    private static boolean isBoundedRaster(int length, int width, int height) {
        return width > 0 && width <= MAX_RASTER_SIDE && height > 0 && height <= MAX_RASTER_SIDE
                && length <= MAX_RASTER_PIXELS && length == width * height;
    }

    private static String decode(LuminanceSource source) {
        QRCodeReader reader = new QRCodeReader();
        BinaryBitmap normal = new BinaryBitmap(new HybridBinarizer(source));
        BinaryBitmap inverted = new BinaryBitmap(new HybridBinarizer(source.invert()));
        String decoded = tryDecode(reader, normal, DECODE_HINTS);
        if (decoded != null) {
            return decoded;
        }
        decoded = tryDecode(reader, inverted, DECODE_HINTS);
        if (decoded != null) {
            return decoded;
        }
        // Dense, clean symbols can defeat finder-pattern detection. Direct sampling is
        // suitable for aligned images; try each orientation without changing camera detection.
        // At most ten reader attempts: two geometric and eight direct-sampling attempts.
        for (int quarterTurns = 0; quarterTurns < 4; quarterTurns++) {
            if (quarterTurns > 0) {
                source = rotateCounterClockwise(source);
                normal = new BinaryBitmap(new HybridBinarizer(source));
                inverted = new BinaryBitmap(new HybridBinarizer(source.invert()));
            }
            decoded = tryDecode(reader, normal, PURE_HINTS);
            if (decoded != null) {
                return decoded;
            }
            decoded = tryDecode(reader, inverted, PURE_HINTS);
            if (decoded != null) {
                return decoded;
            }
        }
        return null;
    }

    private static String tryDecode(QRCodeReader reader, BinaryBitmap bitmap, Map<DecodeHintType, ?> hints) {
        try {
            return canonicalPayload(reader.decode(bitmap, hints));
        } catch (ReaderException unreadable) {
            return null;
        }
    }

    private static String canonicalPayload(Result result) {
        String text = result.getText();
        Map<ResultMetadataType, Object> metadata = result.getResultMetadata();
        if (PqcQr.isCandidate(text) || metadata == null) {
            return text;
        }
        Object byteSegments = metadata.get(ResultMetadataType.BYTE_SEGMENTS);
        if (!(byteSegments instanceof List<?>)) {
            return text;
        }
        List<?> segments = (List<?>) byteSegments;
        int length = 0;
        for (Object segment : segments) {
            if (!(segment instanceof byte[]) || ((byte[]) segment).length > 2017 - length) {
                return text;
            }
            length += ((byte[]) segment).length;
        }
        if (length != LABEL_TRANSPORT_BYTES && length != 2017) {
            return text;
        }
        byte[] transport = new byte[length];
        int offset = 0;
        for (Object segment : segments) {
            byte[] bytes = (byte[]) segment;
            System.arraycopy(bytes, 0, transport, offset, bytes.length);
            offset += bytes.length;
        }
        if (transport[0] != 0) {
            return text;
        }
        String canonical = SecureQr.encodeBase32(Arrays.copyOfRange(transport, 1, transport.length));
        return PqcQr.isCandidate(canonical) ? canonical : text;
    }

    private static LuminanceSource rotateCounterClockwise(LuminanceSource source) {
        int width = source.getWidth();
        int height = source.getHeight();
        byte[] pixels = source.getMatrix();
        byte[] rotated = new byte[pixels.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                rotated[(width - 1 - x) * height + y] = pixels[y * width + x];
            }
        }
        return new PlanarYUVLuminanceSource(rotated, height, width, 0, 0, height, width, false);
    }
}
