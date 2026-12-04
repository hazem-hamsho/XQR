package com.secureqr.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

/** Content types, limits and format helpers for Secure QR. */
public final class SecureQr {
    public static final int MAX_CONTENT_BYTES = 400;
    public static final int MAX_PASSWORD_BYTES = 256;

    private static final int CONTENT_VERSION = 2;
    static final int SALT_BYTES = 16;
    private static final int CONTENT_HEADER_BYTES = 4;
    static final int PLAINTEXT_BYTES = CONTENT_HEADER_BYTES + MAX_CONTENT_BYTES;
    private static final int SYMBOL_BITS = 5;
    static final int KEY_BYTES = 32;
    private static final int ARGON2_MEMORY_KIB = 64 * 1024;
    private static final int ARGON2_ITERATIONS = 3;
    private static final int ARGON2_LANES = 4;
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private SecureQr() {}

    public enum ContentType {
        TEXT(1), LINK(2);

        private final int wireValue;

        ContentType(int wireValue) {
            this.wireValue = wireValue;
        }
    }

    public static final class Decoded {
        private final String text;
        private final ContentType type;
        private final long expiresAtMillis;
        public long getExpiresAtMillis() { return expiresAtMillis; }

        private Decoded(String text, ContentType type) { this(text, type, 0); }
        private Decoded(String text, ContentType type, long expiresAtMillis) {
            this.expiresAtMillis = expiresAtMillis;
            this.text = text;
            this.type = type;
        }

        public String getText() {
            return text;
        }

        public ContentType getType() {
            return type;
        }
    }

    static void encodeContent(String text, ContentType type, byte[] plaintext) {
        if (text == null || type == null) {
            throw new IllegalArgumentException("Content and type are required");
        }
        Arrays.fill(plaintext, (byte) 0);
        ByteBuffer content = ByteBuffer.wrap(plaintext, CONTENT_HEADER_BYTES, MAX_CONTENT_BYTES);
        int contentLength = encodeUtf8(CharBuffer.wrap(text), content, "Content");
        if (type == ContentType.LINK && !isValidHttpUrl(text)) {
            throw new IllegalArgumentException("Invalid HTTP(S) URL");
        }
        plaintext[0] = CONTENT_VERSION;
        plaintext[1] = (byte) type.wireValue;
        plaintext[2] = (byte) (contentLength >>> Byte.SIZE);
        plaintext[3] = (byte) contentLength;
    }

    static void encodeExpiringContent(String text, ContentType type, byte[] plaintext, long deadline) {
        if (deadline <= 0) throw new IllegalArgumentException("Invalid expiry");
        encodeContent(text, type, plaintext);
        int length = ((plaintext[2] & 255) << 8) | (plaintext[3] & 255);
        if (length > MAX_CONTENT_BYTES - 8) throw new IllegalArgumentException("Expiring content exceeds 392 UTF-8 bytes");
        System.arraycopy(plaintext, 4, plaintext, 12, length);
        Arrays.fill(plaintext, 12 + length, plaintext.length, (byte) 0);
        plaintext[0] = 3;
        ByteBuffer.wrap(plaintext, 4, 8).putLong(deadline);
    }

    /** Checks a fixed-length, uppercase and unpadded Base32 outer encoding. */
    static boolean isBase32Candidate(String payload, int byteLength) {
        int expectedChars = base32Size(byteLength);
        if (payload == null || payload.length() != expectedChars) {
            return false;
        }
        int symbol = 0;
        for (int i = 0; i < expectedChars; i++) {
            symbol = BASE32.indexOf(payload.charAt(i));
            if (symbol < 0) {
                return false;
            }
        }
        int unusedBits = expectedChars * SYMBOL_BITS - byteLength * Byte.SIZE;
        return (symbol & ((1 << unusedBits) - 1)) == 0;
    }

    /** Accepts absolute HTTP(S) URLs with a host and no credentials. */
    public static boolean isValidHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && host != null && !host.isEmpty() && uri.getRawUserInfo() == null
                    && uri.getPort() <= 65535 && !uri.getRawAuthority().endsWith(":");
        } catch (URISyntaxException invalid) {
            return false;
        }
    }

    static byte[] encodePassword(char[] password) {
        if (password == null) {
            throw new IllegalArgumentException("Password is required");
        }
        byte[] buffer = new byte[MAX_PASSWORD_BYTES];
        try {
            int length = encodeUtf8(CharBuffer.wrap(password), ByteBuffer.wrap(buffer), "Password");
            return Arrays.copyOf(buffer, length);
        } finally {
            Arrays.fill(buffer, (byte) 0);
        }
    }

    private static int encodeUtf8(CharBuffer input, ByteBuffer output, String field) {
        if (!input.hasRemaining() || input.remaining() > output.remaining()) {
            throw new IllegalArgumentException(field + " has an invalid UTF-8 length");
        }
        int offset = output.position();
        CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder();
        if (!encoder.encode(input, output, true).isUnderflow() || !encoder.flush(output).isUnderflow()) {
            throw new IllegalArgumentException(field + " is invalid or too long in UTF-8");
        }
        return output.position() - offset;
    }

    static void derivePasswordKey(byte[] password, byte[] frame, byte[] output, int offset) {
        Argon2Parameters.Builder builder = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(ARGON2_MEMORY_KIB)
                .withIterations(ARGON2_ITERATIONS)
                .withParallelism(ARGON2_LANES)
                .withSalt(Arrays.copyOf(frame, SALT_BYTES));
        Argon2Parameters parameters = builder.build();
        try {
            Argon2BytesGenerator generator = new Argon2BytesGenerator();
            generator.init(parameters);
            generator.generateBytes(password, output, offset, KEY_BYTES);
        } finally {
            parameters.clear();
            builder.clear();
        }
    }

    static Decoded decodeContent(byte[] plaintext) throws GeneralSecurityException {
        return decodeContentAt(plaintext, System.currentTimeMillis());
    }
    static Decoded decodeContentAt(byte[] plaintext, long now) throws GeneralSecurityException {
        boolean timed = plaintext[0] == 3;
        int offset = timed ? 12 : CONTENT_HEADER_BYTES;
        long deadline = timed ? ByteBuffer.wrap(plaintext, 4, 8).getLong() : 0;
        if (timed && deadline <= 0) throw new GeneralSecurityException("Invalid expiry");
        ContentType type;
        if (plaintext[1] == ContentType.TEXT.wireValue) {
            type = ContentType.TEXT;
        } else if (plaintext[1] == ContentType.LINK.wireValue) {
            type = ContentType.LINK;
        } else {
            throw new GeneralSecurityException("Unknown Secure QR content type");
        }
        int length = ((plaintext[2] & 0xFF) << Byte.SIZE) | (plaintext[3] & 0xFF);
        if ((!timed && plaintext[0] != CONTENT_VERSION) || length < 1 || length > MAX_CONTENT_BYTES - (timed ? 8 : 0)) {
            throw new GeneralSecurityException("Invalid Secure QR content header");
        }
        for (int i = offset + length; i < plaintext.length; i++) {
            if (plaintext[i] != 0) {
                throw new GeneralSecurityException("Invalid Secure QR content padding");
            }
        }

        char[] characters = new char[length];
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
            ByteBuffer content = ByteBuffer.wrap(plaintext, offset, length);
            CharBuffer output = CharBuffer.wrap(characters);
            if (!decoder.decode(content, output, true).isUnderflow() || !decoder.flush(output).isUnderflow()) {
                throw new GeneralSecurityException("Invalid Secure QR content UTF-8");
            }
            String text = new String(characters, 0, output.position());
            if (type == ContentType.LINK && !isValidHttpUrl(text)) {
                throw new GeneralSecurityException("Invalid Secure QR URL");
            }
            if (timed && now >= deadline) throw new MessageExpiredException();
            return new Decoded(text, type, deadline);
        } finally {
            Arrays.fill(characters, '\0');
        }
    }

    private static int base32Size(int byteLength) {
        return (byteLength * Byte.SIZE + SYMBOL_BITS - 1) / SYMBOL_BITS;
    }

    static String encodeBase32(byte[] frame) {
        char[] result = new char[base32Size(frame.length)];
        int position = 0;
        int accumulator = 0;
        int bits = 0;
        for (byte value : frame) {
            accumulator = (accumulator << Byte.SIZE) | (value & 0xFF);
            bits += Byte.SIZE;
            while (bits >= SYMBOL_BITS) {
                bits -= SYMBOL_BITS;
                result[position++] = BASE32.charAt((accumulator >>> bits) & 31);
            }
        }
        if (bits != 0) {
            result[position] = BASE32.charAt((accumulator << (SYMBOL_BITS - bits)) & 31);
        }
        return new String(result);
    }

    static byte[] decodeBase32(String payload, int byteLength) {
        byte[] result = new byte[byteLength];
        int position = 0;
        int accumulator = 0;
        int bits = 0;
        for (int i = 0; i < payload.length(); i++) {
            accumulator = (accumulator << SYMBOL_BITS) | BASE32.indexOf(payload.charAt(i));
            bits += SYMBOL_BITS;
            if (bits >= Byte.SIZE) {
                bits -= Byte.SIZE;
                result[position++] = (byte) (accumulator >>> bits);
            }
        }
        return result;
    }
}
