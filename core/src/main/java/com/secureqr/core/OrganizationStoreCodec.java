package com.secureqr.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Authenticated on-device collection format; it never owns a device key. */
public final class OrganizationStoreCodec {
    public static final int MAX_INSTITUTIONS = 64;
    private static final int MAX_RECORD_CHARS = 2300;
    private static final int MAX_PLAINTEXT_BYTES = 150000;
    private static final String HEADER = "XQR/organization-list/v2";
    private static final String EMPTY_BODY = HEADER + "\n-\n!empty";
    private static final byte[] COLLECTION_AAD = HEADER.getBytes(StandardCharsets.US_ASCII);
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private OrganizationStoreCodec() {}

    public static final class Record {
        private final String id;
        private final String name;
        private final String publicCode;
        private final String encoded;
        private final byte[] wrapped;

        private Record(String name, String publicCode, byte[] wrapped, String encoded) {
            this.id = PqcQr.recipientFingerprint(publicCode).replace("-", "").toLowerCase(Locale.ROOT);
            this.name = name;
            this.publicCode = publicCode;
            this.wrapped = wrapped;
            this.encoded = encoded;
        }

        public String id() { return id; }
        public String name() { return name; }
        public String publicCode() { return publicCode; }
        public String encoded() { return encoded; }
    }

    public static final class Snapshot {
        private final List<Record> records;
        private final String legacyId;

        private Snapshot(List<Record> records, String legacyId) {
            if (records.size() > MAX_INSTITUTIONS) throw new IllegalArgumentException("Invalid institution count");
            Set<String> ids = new HashSet<>();
            for (Record record : records) {
                if (!ids.add(record.id)) throw new IllegalArgumentException("Duplicate institution key");
            }
            if (legacyId != null && (records.isEmpty() || !legacyId.equals(records.get(0).id))) {
                throw new IllegalArgumentException("Invalid legacy identity");
            }
            this.records = Collections.unmodifiableList(new ArrayList<>(records));
            this.legacyId = legacyId;
        }

        public List<Record> records() { return records; }
        public String legacyRecord() { return legacyId == null ? null : records.get(0).encoded; }

        /** A repeated enrollment cannot change the original name or encrypted record. */
        public Snapshot append(Record record) {
            for (Record existing : records) if (existing.id.equals(record.id)) return this;
            if (records.size() == MAX_INSTITUTIONS) throw new IllegalStateException("Institution limit reached");
            List<Record> updated = new ArrayList<>(records);
            updated.add(record);
            return new Snapshot(updated, legacyId);
        }

        /** Removes exactly one identity while retaining every other encrypted record unchanged. */
        public Snapshot remove(String exactId) {
            if (exactId == null || !exactId.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid institution identity");
            }
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).id.equals(exactId)) {
                    List<Record> updated = new ArrayList<>(records);
                    updated.remove(i);
                    return new Snapshot(updated, exactId.equals(legacyId) ? null : legacyId);
                }
            }
            throw new IllegalArgumentException("Unknown institution identity");
        }
    }

    public static Snapshot empty() { return new Snapshot(Collections.emptyList(), null); }

    public static Snapshot migrateLegacy(String value) {
        Record record = parseRecord(value);
        return new Snapshot(Collections.singletonList(record), record.id);
    }

    /** Preserves the original v1 bytes and authentication metadata during migration. */
    public static Record parseRecord(String value) {
        if (value == null || value.length() > MAX_RECORD_CHARS) throw new IllegalArgumentException("Invalid identity record");
        String[] parts = value.split(":", -1);
        if (parts.length != 3) throw new IllegalArgumentException("Invalid identity record");
        byte[] nameBytes = Base64.getDecoder().decode(parts[0]);
        String name = new String(nameBytes, StandardCharsets.UTF_8);
        validateName(name);
        if (!Arrays.equals(name.getBytes(StandardCharsets.UTF_8), nameBytes) || !PqcQr.isRecipientCode(parts[1])) {
            throw new IllegalArgumentException("Invalid identity metadata");
        }
        byte[] wrapped = Base64.getDecoder().decode(parts[2]);
        if (wrapped.length != 92) throw new IllegalArgumentException("Invalid wrapped identity");
        return new Record(name, parts[1], wrapped, value);
    }

    public static Record wrap(String name, byte[] seed, SecretKey key) throws GeneralSecurityException {
        validateName(name);
        String publicCode = PqcQr.publicKeyCode(seed);
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        if (cipher.getIV().length != 12) throw new GeneralSecurityException("Invalid wrapping nonce");
        cipher.updateAAD(recordAad(name, publicCode));
        byte[] wrapped = join(cipher.getIV(), cipher.doFinal(seed));
        String encoded = Base64.getEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8))
                + ":" + publicCode + ":" + Base64.getEncoder().withoutPadding().encodeToString(wrapped);
        return new Record(name, publicCode, wrapped, encoded);
    }

    /** Returns an owned array which the caller must clear after use. */
    public static byte[] unwrap(Record record, SecretKey key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, record.wrapped, 0, 12));
        cipher.updateAAD(recordAad(record.name, record.publicCode));
        byte[] seed = cipher.doFinal(record.wrapped, 12, record.wrapped.length - 12);
        try {
            if (seed.length != 64 || !PqcQr.publicKeyCode(seed).equals(record.publicCode)) {
                throw new GeneralSecurityException("Invalid identity key");
            }
            return seed;
        } catch (RuntimeException | GeneralSecurityException failure) {
            Arrays.fill(seed, (byte) 0);
            throw failure;
        }
    }

    public static String seal(Snapshot snapshot, SecretKey key) throws GeneralSecurityException {
        StringBuilder body = new StringBuilder(HEADER).append('\n')
                .append(snapshot.legacyId == null ? "-" : snapshot.legacyId);
        if (snapshot.records.isEmpty()) {
            body = new StringBuilder(EMPTY_BODY);
        } else {
            for (Record record : snapshot.records) body.append('\n').append(record.encoded);
        }
        byte[] plaintext = body.toString().getBytes(StandardCharsets.US_ASCII);
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key);
            if (cipher.getIV().length != 12) throw new GeneralSecurityException("Invalid collection nonce");
            cipher.updateAAD(COLLECTION_AAD);
            return Base64.getEncoder().withoutPadding().encodeToString(join(cipher.getIV(), cipher.doFinal(plaintext)));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    public static Snapshot open(String value, SecretKey key) throws GeneralSecurityException {
        try {
            if (value == null || value.length() > (MAX_PLAINTEXT_BYTES + 28) * 4 / 3 + 4) {
                throw new IllegalArgumentException("Invalid collection size");
            }
            byte[] encrypted = Base64.getDecoder().decode(value);
            if (encrypted.length < 29 || encrypted.length > MAX_PLAINTEXT_BYTES + 28) {
                throw new IllegalArgumentException("Invalid collection size");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, encrypted, 0, 12));
            cipher.updateAAD(COLLECTION_AAD);
            byte[] plaintext = cipher.doFinal(encrypted, 12, encrypted.length - 12);
            try {
                String body = new String(plaintext, StandardCharsets.US_ASCII);
                if (!Arrays.equals(plaintext, body.getBytes(StandardCharsets.US_ASCII))) {
                    throw new IllegalArgumentException("Invalid collection encoding");
                }
                if (EMPTY_BODY.equals(body)) return empty();
                String[] lines = body.split("\n", -1);
                if (lines.length < 3 || lines.length > MAX_INSTITUTIONS + 2 || !HEADER.equals(lines[0])) {
                    throw new IllegalArgumentException("Invalid collection records");
                }
                List<Record> records = new ArrayList<>();
                for (int i = 2; i < lines.length; i++) records.add(parseRecord(lines[i]));
                return new Snapshot(records, lines[1].equals("-") ? null : lines[1]);
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        } catch (IllegalArgumentException failure) {
            throw new GeneralSecurityException("Invalid institution collection", failure);
        }
    }

    private static void validateName(String name) {
        if (name == null) throw new IllegalArgumentException("Invalid institution name");
        byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
        boolean blank = true;
        for (int i = 0; i < name.length(); i++) {
            char character = name.charAt(i);
            if (!Character.isWhitespace(character) && !Character.isSpaceChar(character)) blank = false;
        }
        if (blank || bytes.length > 80 || !new String(bytes, StandardCharsets.UTF_8).equals(name)) {
            throw new IllegalArgumentException("Invalid institution name");
        }
    }

    private static byte[] recordAad(String name, String publicCode) {
        return ("XQR/organization-storage/v1:"
                + Base64.getEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8))
                + ":" + publicCode).getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] join(byte[] first, byte[] second) {
        byte[] joined = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }
}
