package com.secureqr.core;

import java.util.ArrayDeque;
import java.util.regex.Pattern;

/** Intentionally has no free-text event or metadata API. Never receives application data. */
public final class DiagnosticLog {
    public enum Event { APP_START, RESUME, PAUSE, ROUTE, OPERATION_FAILED, CAMERA_ERROR,
        IMAGE_PICK, IMAGE_READ_ERROR, EXPORT_START, EXPORT_OK, EXPORT_ERROR,
        REPORT_OPEN, REPORT_SHARE, CRASH, UI_ERROR }
    public enum Screen { HOME, ORGANIZATIONS, CHOOSE_ORGANIZATION, ORGANIZATION_DETAIL,
        NEW_ORGANIZATION, CREATE, ENROLLMENT, JOIN, CAMERA, UNLOCK, RESULT,
        PREVIEW, LABEL, LOCK_SETTINGS, LOCKED, OTHER }
    private static final String HEADER = "XQR_DIAGNOSTICS_V1\n";
    private static final Pattern DETAIL = Pattern.compile("[A-Za-z0-9_.$#:;\\-]{0,320}");
    private final ArrayDeque<String> records = new ArrayDeque<>();
    private final int capacity;
    public DiagnosticLog(int capacity) {
        if (capacity < 1 || capacity > 128) throw new IllegalArgumentException("capacity");
        this.capacity = capacity;
    }
    public synchronized void record(Event event, Screen screen, long time) { append(event, screen, time, ""); }
    public synchronized void failure(Event event, Screen screen, long time, Throwable failure) {
        StringBuilder detail = new StringBuilder(failure.getClass().getName());
        int count = 0;
        for (StackTraceElement frame : failure.getStackTrace()) {
            if (count++ == 4) break;
            detail.append(';').append(frame.getClassName()).append('#').append(frame.getMethodName())
                .append(':').append(frame.getLineNumber());
        }
        String safe = detail.substring(0, Math.min(320, detail.length()));
        append(event, screen, time, DETAIL.matcher(safe).matches() ? safe : failure.getClass().getName());
    }
    private void append(Event event, Screen screen, long time, String detail) {
        if (event == null || screen == null || time < 0 || !DETAIL.matcher(detail).matches()) return;
        while (records.size() >= capacity) records.removeFirst();
        records.addLast(time + "\t" + event.name() + "\t" + screen.name() + "\t" + detail);
    }
    public synchronized int size() { return records.size(); }
    public synchronized String snapshot() { return HEADER + String.join("\n", records) + (records.isEmpty() ? "" : "\n"); }
    public synchronized void restore(String input) {
        if (input == null || input.length() > 65536 || !input.startsWith(HEADER)) return;
        for (String row : input.substring(HEADER.length()).split("\n")) {
            String[] fields = row.split("\t", -1);
            if (fields.length != 4) continue;
            try { append(Event.valueOf(fields[1]), Screen.valueOf(fields[2]), Long.parseLong(fields[0]), fields[3]); }
            catch (IllegalArgumentException ignored) { }
        }
    }
}
