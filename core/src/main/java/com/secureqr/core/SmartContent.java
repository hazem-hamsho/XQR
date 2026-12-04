package com.secureqr.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local link recognition; spans always refer to the unchanged UTF-16 input. */
public final class SmartContent {
    private SmartContent() {}

    public static final class Link {
        private final int start;
        private final int end;
        private final String url;

        private Link(int start, int end, String url) {
            this.start = start;
            this.end = end;
            this.url = url;
        }

        public int start() { return start; }
        public int end() { return end; }
        public String url() { return url; }
    }

    /** Only an exact already-valid HTTP(S) URL uses the existing LINK wire type. */
    public static SecureQr.ContentType typeOf(String text) {
        return SecureQr.isValidHttpUrl(text) ? SecureQr.ContentType.LINK : SecureQr.ContentType.TEXT;
    }

    public static List<Link> links(String text) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        // An entire valid URL is unambiguous: punctuation belongs to its original target.
        if (isSafeTarget(text)) return Collections.singletonList(new Link(0, text.length(), text));
        if (isBareDomain(text)) return Collections.singletonList(new Link(0, text.length(), "https://" + text));
        List<Link> result = new ArrayList<>();
        int cursor = 0;
        while (cursor < text.length()) {
            if (isDelimiter(text.charAt(cursor))) {
                cursor++;
                continue;
            }
            int tokenStart = cursor;
            while (cursor < text.length() && !isDelimiter(text.charAt(cursor))) cursor++;
            int tokenEnd = cursor;
            for (int start = tokenStart; start < tokenEnd; start++) {
                boolean www = text.regionMatches(true, start, "www.", 0, 4);
                boolean http = text.regionMatches(true, start, "https://", 0, 8)
                        || text.regionMatches(true, start, "http://", 0, 7);
                if ((!www && !http) || (start > tokenStart && !isBoundary(text.charAt(start - 1)))) continue;
                // A URL embedded in another scheme or an email is never a separate link.
                boolean allowedPrefix = true;
                for (int i = tokenStart; i < start; i++) {
                    if (text.charAt(i) == ':' || text.charAt(i) == '@') allowedPrefix = false;
                }
                int end = trimEnd(text, start, tokenEnd);
                String displayed = text.substring(start, end);
                String target = www ? "https://" + displayed : displayed;
                if (allowedPrefix && isSafeTarget(target)) result.add(new Link(start, end, target));
                // Consume the entire token, including rejected/malformed URLs.
                break;
            }
        }
        return Collections.unmodifiableList(result);
    }

    private static boolean isDelimiter(char value) {
        return Character.isWhitespace(value) || Character.isSpaceChar(value)
                || value == '<' || value == '>' || value == '"' || value == '\'';
    }

    private static boolean isBoundary(char value) {
        if (Character.isLetterOrDigit(value) || Character.getType(value) == Character.NON_SPACING_MARK) return false;
        return "/:@._-#%&=".indexOf(value) < 0;
    }

    private static boolean isSafeTarget(String target) {
        for (int i = 0; i < target.length(); i++) {
            char value = target.charAt(i);
            if (Character.isISOControl(value) || Character.getType(value) == Character.FORMAT) return false;
        }
        return SecureQr.isValidHttpUrl(target);
    }

    private static int trimEnd(String text, int start, int end) {
        int parentheses = 0;
        int squares = 0;
        int braces = 0;
        for (int i = start; i < end; i++) {
            switch (text.charAt(i)) {
                case '(': parentheses++; break;
                case ')': parentheses--; break;
                case '[': squares++; break;
                case ']': squares--; break;
                case '{': braces++; break;
                case '}': braces--; break;
                default: break;
            }
        }
        while (end > start) {
            char last = text.charAt(end - 1);
            if (".,;:!?\u060c\u061b\u061f\u3002\uff0c\uff01\uff1f".indexOf(last) >= 0) {
                end--;
            } else if (last == ')' && parentheses < 0) {
                parentheses++;
                end--;
            } else if (last == ']' && squares < 0) {
                squares++;
                end--;
            } else if (last == '}' && braces < 0) {
                braces++;
                end--;
            } else {
                break;
            }
        }
        return end;
    }

    private static boolean isBareDomain(String text) {
        String target = "https://" + text;
        if (!isSafeTarget(target)) return false;
        try {
            String host = new URI(target).getHost();
            return host != null && host.length() <= 253 && host.matches(
                    "(?i)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");
        } catch (URISyntaxException invalid) {
            return false;
        }
    }
}
