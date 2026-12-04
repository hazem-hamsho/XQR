package com.secureqr.core;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.DestroyFailedException;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator;
import org.bouncycastle.crypto.kems.MLKEMExtractor;
import org.bouncycastle.crypto.kems.MLKEMGenerator;
import org.bouncycastle.crypto.params.HKDFParameters;
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters;
import org.bouncycastle.crypto.params.MLKEMParameters;
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters;

/** Recipient-specific Secure QR envelopes using FIPS 203 ML-KEM-1024. */
public final class PqcQr1024 {
    private static final MLKEMParameters PARAMETERS = MLKEMParameters.ml_kem_1024;
    private static final int PUBLIC_KEY_BYTES = 1568;
    private static final int PRIVATE_SEED_BYTES = 64;
    private static final int ENCAPSULATION_BYTES = 1568;
    private static final int SHARED_SECRET_BYTES = 32;
    private static final int NONCE_OFFSET = SecureQr.SALT_BYTES;
    private static final int NONCE_BYTES = 12;
    private static final int ENCAPSULATION_OFFSET = NONCE_OFFSET + NONCE_BYTES;
    private static final int HEADER_BYTES = ENCAPSULATION_OFFSET + ENCAPSULATION_BYTES;
    private static final int TAG_BYTES = 16;
    private static final int ENCRYPTED_BYTES = SecureQr.PLAINTEXT_BYTES + TAG_BYTES;
    private static final int FRAME_BYTES = HEADER_BYTES + ENCRYPTED_BYTES;
    private static final byte[] KEY_CONTEXT = "SecureQR/3 ML-KEM-1024 AES-256-GCM".getBytes(StandardCharsets.US_ASCII);
    private static final String HEX = "0123456789ABCDEF";
    private static final SecureRandom RANDOM = new SecureRandom();

    private PqcQr1024() {}

    public static final class MatchedDecoded {
        private final int recipientIndex;
        private final SecureQr.Decoded decoded;

        private MatchedDecoded(int recipientIndex, SecureQr.Decoded decoded) {
            this.recipientIndex = recipientIndex;
            this.decoded = decoded;
        }

        public int recipientIndex() {
            return recipientIndex;
        }

        public SecureQr.Decoded decoded() {
            return decoded;
        }
    }

    public static final class RecipientKeys {
        private final String publicKeyCode;
        private final byte[] privateKey;

        private RecipientKeys(String publicKeyCode, byte[] privateKey) {
            this.publicKeyCode = publicKeyCode;
            this.privateKey = privateKey;
        }

        public String publicKeyCode() {
            return publicKeyCode;
        }

        /** Returns the caller-owned 64-byte ML-KEM seed. Clear this array after storing it. */
        public byte[] privateKeyBytes() {
            return privateKey;
        }
    }

    public static RecipientKeys generateRecipientKeys() {
        MLKEMKeyPairGenerator generator = new MLKEMKeyPairGenerator();
        generator.init(new MLKEMKeyGenerationParameters(RANDOM, PARAMETERS));
        AsymmetricCipherKeyPair keys = generator.generateKeyPair();
        MLKEMPrivateKeyParameters privateKey = (MLKEMPrivateKeyParameters) keys.getPrivate();
        MLKEMPublicKeyParameters publicKey = (MLKEMPublicKeyParameters) keys.getPublic();
        try {
            byte[] master = privateKey.getSeed();
            return new RecipientKeys(publicKeyCode(master), master);
        } finally {
            privateKey.destroy();
        }
    }

    public static boolean isRecipientCode(String code) {
        if (!SecureQr.isBase32Candidate(code, PUBLIC_KEY_BYTES)) {
            return false;
        }
        try {
            readPublicKey(code);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public static String publicKeyCode(byte[] privateSeed) {
        if (privateSeed == null || privateSeed.length != PRIVATE_SEED_BYTES) {
            throw new IllegalArgumentException("Invalid organization key size");
        }
        MLKEMPrivateKeyParameters key = privateKeyFromMaster(privateSeed);
        try {
            return SecureQr.encodeBase32(key.getPublicKey());
        } finally {
            key.destroy();
        }
    }

    /** Returns the complete SHA-256 digest of the raw encapsulation key for comparison. */
    public static String recipientFingerprint(String publicKeyCode) {
        byte[] digest = sha256().digest(readPublicKey(publicKeyCode).getEncoded());
        StringBuilder fingerprint = new StringBuilder(71);
        for (int i = 0; i < digest.length; i++) {
            if (i > 0 && i % 4 == 0) {
                fingerprint.append('-');
            }
            fingerprint.append(HEX.charAt((digest[i] & 0xFF) >>> 4));
            fingerprint.append(HEX.charAt(digest[i] & 0x0F));
        }
        return fingerprint.toString();
    }

    /** Checks the length, alphabet and unused bits of the encrypted envelope before cryptography. */
    public static boolean isCandidate(String code) {
        return SecureQr.isBase32Candidate(code, FRAME_BYTES);
    }

    public static String encrypt(String text, SecureQr.ContentType type, char[] password, String publicKeyCode) {
        return encryptExpiring(text, type, password, publicKeyCode, 0);
    }

    public static String encryptExpiring(String text, SecureQr.ContentType type, char[] password, String publicKeyCode, long deadline) {
        MLKEMPublicKeyParameters publicKey = readPublicKey(publicKeyCode);
        byte[] plaintext = new byte[SecureQr.PLAINTEXT_BYTES];
        byte[] key = new byte[SecureQr.KEY_BYTES];
        byte[] passwordBytes = null;
        byte[] shared = null;
        try {
            if (deadline == 0) SecureQr.encodeContent(text, type, plaintext);
            else SecureQr.encodeExpiringContent(text, type, plaintext, deadline);
            passwordBytes = SecureQr.encodePassword(password);
            byte[] saltAndNonce = new byte[ENCAPSULATION_OFFSET];
            RANDOM.nextBytes(saltAndNonce);
            byte[] frame = Arrays.copyOf(saltAndNonce, FRAME_BYTES);

            byte[] publicDigest = sha256().digest(publicKey.getEncoded());
            SecretWithEncapsulation encapsulated = new MLKEMGenerator(RANDOM).generateEncapsulated(publicKey);
            try {
                byte[] encapsulation = encapsulated.getEncapsulation();
                System.arraycopy(encapsulation, 0, frame, ENCAPSULATION_OFFSET, ENCAPSULATION_BYTES);
                shared = encapsulated.getSecret();
            } finally {
                encapsulated.destroy();
            }

            deriveAesKey(passwordBytes, shared, frame, publicDigest, key);
            Cipher cipher = initCipher(Cipher.ENCRYPT_MODE, frame, key);
            cipher.doFinal(plaintext, 0, plaintext.length, frame, HEADER_BYTES);
            return SecureQr.encodeBase32(frame);
        } catch (GeneralSecurityException | DestroyFailedException failure) {
            throw new IllegalStateException("Unable to encrypt Secure QR content", failure);
        } finally {
            clear(shared);
            clear(passwordBytes);
            clear(key);
            clear(plaintext);
        }
    }

    public static SecureQr.Decoded decrypt(String code, char[] password, byte[] privateKey) throws GeneralSecurityException {
        if (!isCandidate(code)) {
            throw new IllegalArgumentException("Invalid Secure QR payload");
        }
        if (privateKey == null || privateKey.length != PRIVATE_SEED_BYTES) {
            throw new IllegalArgumentException("Invalid Secure QR private key size");
        }
        byte[] frame = SecureQr.decodeBase32(code, FRAME_BYTES);
        byte[] plaintext = new byte[SecureQr.PLAINTEXT_BYTES];
        byte[] key = new byte[SecureQr.KEY_BYTES];
        byte[] passwordBytes = null;
        byte[] shared = null;
        MLKEMPrivateKeyParameters recipient = privateKeyFromMaster(privateKey);
        try {
            byte[] publicDigest = sha256().digest(recipient.getPublicKey());
            passwordBytes = SecureQr.encodePassword(password);
            byte[] encapsulation = Arrays.copyOfRange(frame, ENCAPSULATION_OFFSET, HEADER_BYTES);
            shared = new MLKEMExtractor(recipient).extractSecret(encapsulation);
            deriveAesKey(passwordBytes, shared, frame, publicDigest, key);
            Cipher cipher = initCipher(Cipher.DECRYPT_MODE, frame, key);
            int decryptedBytes = cipher.doFinal(frame, HEADER_BYTES, ENCRYPTED_BYTES, plaintext, 0);
            if (decryptedBytes != SecureQr.PLAINTEXT_BYTES) {
                throw new GeneralSecurityException("Invalid Secure QR content size");
            }
            return SecureQr.decodeContent(plaintext);
        } finally {
            clear(shared);
            clear(passwordBytes);
            clear(key);
            clear(plaintext);
            recipient.destroy();
        }
    }

    /** Tries up to 64 enrolled recipients, deriving the password key once for the envelope. */
    public static MatchedDecoded decryptAny(String code, char[] password, List<byte[]> privateSeeds)
            throws GeneralSecurityException {
        if (!isCandidate(code)) {
            throw new IllegalArgumentException("Invalid Secure QR payload");
        }
        if (privateSeeds == null || privateSeeds.isEmpty() || privateSeeds.size() > 64) {
            throw new IllegalArgumentException("Between 1 and 64 Secure QR private keys are required");
        }
        byte[][] seeds = privateSeeds.toArray(new byte[0][]);
        if (seeds.length == 0 || seeds.length > 64) {
            throw new IllegalArgumentException("Between 1 and 64 Secure QR private keys are required");
        }
        for (byte[] seed : seeds) {
            if (seed == null || seed.length != PRIVATE_SEED_BYTES) {
                throw new IllegalArgumentException("Invalid Secure QR private key size");
            }
        }

        byte[] frame = SecureQr.decodeBase32(code, FRAME_BYTES);
        byte[] passwordKey = new byte[SecureQr.KEY_BYTES];
        byte[] passwordBytes = null;
        byte[] encapsulation = null;
        try {
            passwordBytes = SecureQr.encodePassword(password);
            SecureQr.derivePasswordKey(passwordBytes, frame, passwordKey, 0);
            encapsulation = Arrays.copyOfRange(frame, ENCAPSULATION_OFFSET, HEADER_BYTES);
            for (int i = 0; i < seeds.length; i++) {
                try {
                    return new MatchedDecoded(i, decryptWithPasswordKey(frame, encapsulation, passwordKey, seeds[i]));
                } catch (AEADBadTagException noMatch) {
                    // Only an authentication failure means another enrolled recipient can be tried.
                }
            }
            throw new AEADBadTagException("Unable to authenticate Secure QR content");
        } finally {
            clear(passwordBytes);
            clear(passwordKey);
            clear(encapsulation);
            clear(frame);
        }
    }

    private static SecureQr.Decoded decryptWithPasswordKey(byte[] frame, byte[] encapsulation,
            byte[] passwordKey, byte[] privateSeed) throws GeneralSecurityException {
        byte[] seed = privateSeed.clone();
        byte[] plaintext = new byte[SecureQr.PLAINTEXT_BYTES];
        byte[] key = new byte[SecureQr.KEY_BYTES];
        byte[] input = new byte[SHARED_SECRET_BYTES + SecureQr.KEY_BYTES];
        byte[] shared = null;
        byte[] publicDigest = null;
        MLKEMPrivateKeyParameters recipient = null;
        try {
            recipient = privateKeyFromMaster(seed);
            publicDigest = sha256().digest(recipient.getPublicKey());
            shared = new MLKEMExtractor(recipient).extractSecret(encapsulation);
            System.arraycopy(shared, 0, input, 0, SHARED_SECRET_BYTES);
            System.arraycopy(passwordKey, 0, input, SHARED_SECRET_BYTES, SecureQr.KEY_BYTES);
            expandAesKey(input, frame, publicDigest, key);
            Cipher cipher = initCipher(Cipher.DECRYPT_MODE, frame, key);
            int decryptedBytes = cipher.doFinal(frame, HEADER_BYTES, ENCRYPTED_BYTES, plaintext, 0);
            if (decryptedBytes != SecureQr.PLAINTEXT_BYTES) {
                throw new GeneralSecurityException("Invalid Secure QR content size");
            }
            return SecureQr.decodeContent(plaintext);
        } finally {
            clear(seed);
            clear(shared);
            clear(input);
            clear(publicDigest);
            clear(key);
            clear(plaintext);
            if (recipient != null) {
                recipient.destroy();
            }
        }
    }

    private static MLKEMPublicKeyParameters readPublicKey(String publicKeyCode) {
        if (!SecureQr.isBase32Candidate(publicKeyCode, PUBLIC_KEY_BYTES)) {
            throw new IllegalArgumentException("Invalid Secure QR recipient key");
        }
        // Bouncy Castle checks the FIPS 203 encapsulation key length and coefficient bounds here.
        return new MLKEMPublicKeyParameters(PARAMETERS, SecureQr.decodeBase32(publicKeyCode, PUBLIC_KEY_BYTES));
    }

    private static void deriveAesKey(byte[] password, byte[] shared, byte[] frame, byte[] publicDigest, byte[] key) {
        byte[] input = Arrays.copyOf(shared, SHARED_SECRET_BYTES + SecureQr.KEY_BYTES);
        try {
            SecureQr.derivePasswordKey(password, frame, input, SHARED_SECRET_BYTES);
            expandAesKey(input, frame, publicDigest, key);
        } finally {
            clear(input);
        }
    }

    private static void expandAesKey(byte[] input, byte[] frame, byte[] publicDigest, byte[] key) {
        byte[] headerDigest = null;
        byte[] info = null;
        byte[] hkdfSalt = null;
        try {
            MessageDigest hash = sha256();
            hash.update(frame, 0, HEADER_BYTES);
            headerDigest = hash.digest();
            info = Arrays.copyOf(KEY_CONTEXT, KEY_CONTEXT.length + headerDigest.length + publicDigest.length);
            System.arraycopy(headerDigest, 0, info, KEY_CONTEXT.length, headerDigest.length);
            System.arraycopy(publicDigest, 0, info, KEY_CONTEXT.length + headerDigest.length, publicDigest.length);
            hkdfSalt = Arrays.copyOfRange(frame, NONCE_OFFSET, ENCAPSULATION_OFFSET);
            HKDFBytesGenerator hkdf = new HKDFBytesGenerator(new SHA256Digest());
            hkdf.init(new HKDFParameters(input, hkdfSalt, info));
            hkdf.generateBytes(key, 0, key.length);
        } finally {
            clear(headerDigest);
            clear(info);
            clear(hkdfSalt);
        }
    }

    private static Cipher initCipher(int mode, byte[] frame, byte[] key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BYTES * Byte.SIZE, frame, NONCE_OFFSET, NONCE_BYTES));
        cipher.updateAAD(frame, 0, HEADER_BYTES);
        return cipher;
    }

    private static MLKEMPrivateKeyParameters privateKeyFromMaster(byte[] master) {
        byte[] seed = new byte[64];
        try {
            HKDFBytesGenerator kdf = new HKDFBytesGenerator(new SHA256Digest());
            kdf.init(new HKDFParameters(master, null, "XQR/ML-KEM-1024/seed/v1".getBytes(StandardCharsets.US_ASCII)));
            kdf.generateBytes(seed, 0, seed.length);
            return new MLKEMPrivateKeyParameters(PARAMETERS, seed);
        } finally { clear(seed); }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    private static void clear(byte[] bytes) {
        if (bytes != null) {
            Arrays.fill(bytes, (byte) 0);
        }
    }
}
