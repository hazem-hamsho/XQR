package com.secureqr.core;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;
import java.io.ByteArrayInputStream;

public class SupportDiagnosticsTest {
    @Test public void retainsOnlyRecentTypedEvents() {
        DiagnosticLog log = new DiagnosticLog(3);
        for (int i = 0; i < 8; i++) log.record(DiagnosticLog.Event.ROUTE, DiagnosticLog.Screen.HOME, i);
        assertEquals(3, log.size());
        assertFalse(log.snapshot().contains("\n0\t"));
        assertTrue(log.snapshot().contains("\n7\tROUTE\tHOME\t"));
    }

    @Test public void errorsNeverIncludeMessagesPathsOrSuppressedSecrets() {
        DiagnosticLog log = new DiagnosticLog(8);
        Exception secret = new IllegalArgumentException("PASSWORD https://secret.example /private/key");
        secret.addSuppressed(new Exception("SUPPRESSED_SECRET"));
        secret.setStackTrace(new StackTraceElement[] {
            new StackTraceElement("com.secureqr.android.SecretFormsKt", "create", "/secret/institution-name", 42)
        });
        log.failure(DiagnosticLog.Event.OPERATION_FAILED, DiagnosticLog.Screen.CREATE, 100, secret);
        String result = log.snapshot();
        assertTrue(result.contains("IllegalArgumentException"));
        assertTrue(result.contains("SecretFormsKt#create:42"));
        for (String forbidden : new String[]{"PASSWORD", "secret.example", "/private", "/secret", "SUPPRESSED_SECRET"})
            assertFalse(forbidden, result.contains(forbidden));
    }

    @Test public void rejectsMalformedRestoreAndKeepsValidRecords() {
        DiagnosticLog log = new DiagnosticLog(8);
        log.record(DiagnosticLog.Event.APP_START, DiagnosticLog.Screen.HOME, 20);
        String valid = log.snapshot();
        DiagnosticLog restored = new DiagnosticLog(8);
        restored.restore(valid + "21\tUNKNOWN\tHOME\tSECRET\n22\tROUTE\tUNKNOWN\tSECRET\n23\tROUTE\tHOME\tpath=/secret\n");
        assertEquals(valid, restored.snapshot());
        restored.restore("x".repeat(70_000));
        assertEquals(valid, restored.snapshot());
    }

    @Test public void archiveContainsOnlyReadableDescriptionAndSanitizedLog() throws Exception {
        DiagnosticLog log = new DiagnosticLog(8);
        log.record(DiagnosticLog.Event.ROUTE, DiagnosticLog.Screen.CAMERA, 100);
        String description = "الكاميرا تتوقف عند قراءة الرمز";
        byte[] zip = SupportReport.create(description, "App: 0.7.0\nAndroid API: 36", log.snapshot());
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            java.util.zip.ZipEntry entry;
            while ((entry = input.getNextEntry()) != null)
                entries.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertEquals(java.util.Set.of("Report.txt", "Diagnostics.txt"), entries.keySet());
        assertTrue(entries.get("Report.txt").contains(description));
        assertTrue(entries.get("Diagnostics.txt").contains("CAMERA"));
        assertFalse(entries.get("Diagnostics.txt").contains(description));
        assertTrue(zip.length < 131072);
    }

    @Test public void refusesBlankOrOversizeReports() {
        for (String text : new String[]{" ", "x".repeat(2001)}) {
            try { SupportReport.create(text, "App: XQR", ""); fail("Invalid report accepted"); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
