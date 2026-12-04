package com.secureqr.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class SupportReport {
    private SupportReport() { }
    public static byte[] create(String description, String metadata, String snapshot) {
        if (description == null || description.isBlank() || description.codePointCount(0, description.length()) > 2000
            || metadata == null || metadata.length() > 4096) throw new IllegalArgumentException("report size");
        DiagnosticLog safe = new DiagnosticLog(128);
        safe.restore(snapshot);
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
                entry(zip, "Report.txt", "XQR / SUPPORT\n\n" + metadata + "\n\nDescription\n-----------\n" + description + "\n");
                entry(zip, "Diagnostics.txt", "XQR / DIAGNOSTICS\n" + metadata + "\n\nTimestamp: Unix milliseconds (UTC)\nColumns: timestamp / event / screen / exception frames\n\n" + safe.snapshot());
            }
            byte[] result = buffer.toByteArray();
            if (result.length > 131072) throw new IllegalArgumentException("report size");
            return result;
        } catch (IOException impossible) { throw new IllegalStateException("report encoding", impossible); }
    }
    private static void entry(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(text.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
    }
}
