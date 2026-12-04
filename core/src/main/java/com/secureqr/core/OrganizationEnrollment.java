package com.secureqr.core;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** A password-protected transfer of the shared organization seed. */
public final class OrganizationEnrollment {
    private static final int HEADER_BYTES = 28;
    private static final int BODY_BYTES = 148;
    private static final int FRAME_BYTES = 192;
    private static final int NAME_BYTES = 80;
    private static final int SEED_OFFSET = 82;
    private static final byte[] DOMAIN =
            "XQR/organization-enrollment/v1".getBytes(StandardCharsets.US_ASCII);
    private static final SecureRandom RANDOM = new SecureRandom();

    private OrganizationEnrollment() {}

    public static final class Enrollment {
        private final String name;
        private final byte[] seed;

        private Enrollment(String name, byte[] seed) {
            this.name = name;
            this.seed = seed;
        }

        public String organizationName() { return name; }

        /** The caller must clear this owned array after storage or use. */
        public byte[] privateKeyBytes() { return seed; }
    }

    public static boolean isCandidate(String code) {
        return SecureQr.isBase32Candidate(code, FRAME_BYTES);
    }

    public static String encrypt(String organizationName, byte[] privateSeed, char[] password) {
        if (privateSeed == null || privateSeed.length != 64) {
            throw new IllegalArgumentException("Invalid organization seed");
        }
        byte[] body = new byte[BODY_BYTES];
        byte[] key = new byte[32];
        byte[] encodedPassword = null;
        try {
            byte[] name = encodeName(organizationName);
            body[0] = 1;
            body[1] = (byte) name.length;
            System.arraycopy(name, 0, body, 2, name.length);
            System.arraycopy(privateSeed, 0, body, SEED_OFFSET, 64);
            PqcQr.publicKeyCode(privateSeed);
            byte[] frame = new byte[FRAME_BYTES];
            byte[] header = new byte[HEADER_BYTES];
            RANDOM.nextBytes(header);
            System.arraycopy(header, 0, frame, 0, HEADER_BYTES);
            encodedPassword = SecureQr.encodePassword(password);
            SecureQr.derivePasswordKey(encodedPassword, frame, key, 0);
            initCipher(Cipher.ENCRYPT_MODE, key, frame).doFinal(body, 0, body.length, frame, HEADER_BYTES);
            return SecureQr.encodeBase32(frame);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Could not create enrollment", failure);
        } finally {
            Arrays.fill(body, (byte) 0);
            Arrays.fill(key, (byte) 0);
            if (encodedPassword != null) Arrays.fill(encodedPassword, (byte) 0);
        }
    }

    public static Enrollment decrypt(String code, char[] password) throws GeneralSecurityException {
        if (!isCandidate(code)) throw new IllegalArgumentException("Invalid enrollment");
        byte[] frame = SecureQr.decodeBase32(code, FRAME_BYTES);
        byte[] body = new byte[BODY_BYTES];
        byte[] key = new byte[32];
        byte[] encodedPassword = null;
        try {
            encodedPassword = SecureQr.encodePassword(password);
            SecureQr.derivePasswordKey(encodedPassword, frame, key, 0);
            initCipher(Cipher.DECRYPT_MODE, key, frame)
                    .doFinal(frame, HEADER_BYTES, BODY_BYTES + 16, body, 0);
            int nameLength = body[1] & 0xFF;
            if (body[0] != 1 || nameLength < 1 || nameLength > NAME_BYTES
                    || body[146] != 0 || body[147] != 0) {
                throw new GeneralSecurityException("Invalid enrollment body");
            }
            for (int i = 2 + nameLength; i < SEED_OFFSET; i++) {
                if (body[i] != 0) throw new GeneralSecurityException("Invalid name padding");
            }
            String name = StandardCharsets.UTF_8.newDecoder()
                    .decode(ByteBuffer.wrap(body, 2, nameLength)).toString();
            if (name.trim().isEmpty()) throw new GeneralSecurityException("Empty organization name");
            byte[] seed = Arrays.copyOfRange(body, SEED_OFFSET, SEED_OFFSET + 64);
            try {
                PqcQr.publicKeyCode(seed);
                return new Enrollment(name, seed);
            } catch (RuntimeException failure) {
                Arrays.fill(seed, (byte) 0);
                throw new GeneralSecurityException("Invalid organization key", failure);
            }
        } catch (CharacterCodingException failure) {
            throw new GeneralSecurityException("Invalid organization name", failure);
        } finally {
            Arrays.fill(body, (byte) 0);
            Arrays.fill(key, (byte) 0);
            if (encodedPassword != null) Arrays.fill(encodedPassword, (byte) 0);
        }
    }

    private static byte[] encodeName(String name) {
        if (name == null || name.trim().isEmpty() || name.length() > NAME_BYTES) {
            throw new IllegalArgumentException("Invalid organization name");
        }
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(name));
            if (encoded.remaining() > NAME_BYTES) throw new IllegalArgumentException("Organization name too long");
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException failure) {
            throw new IllegalArgumentException("Invalid organization name", failure);
        }
    }

    private static Cipher initCipher(int mode, byte[] key, byte[] frame) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, frame, 16, 12));
        cipher.updateAAD(DOMAIN);
        cipher.updateAAD(frame, 0, HEADER_BYTES);
        return cipher;
    }
}
