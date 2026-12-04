package com.secureqr.core;

import static com.secureqr.core.SecureQr.ContentType.LINK;
import static com.secureqr.core.SecureQr.ContentType.TEXT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.security.GeneralSecurityException;
import javax.crypto.AEADBadTagException;
import org.junit.Test;

public class PqcQrTest {
    static final PqcQr.RecipientKeys RECIPIENT = PqcQr.generateRecipientKeys();
    static final String PASSWORD = "  p\u00e4ss\ud83d\udd11  ";
    static final String TEXT_VALUE = "  \u0645\u0631\u062d\u0628\u0627 cafe\u0301 \ud83d\udc31\n";
    static final String MESSAGE = PqcQr.encrypt(TEXT_VALUE, TEXT, PASSWORD.toCharArray(), RECIPIENT.publicKeyCode());

    @Test
    public void recipientCodeAndFingerprintIdentifyTheKey() {
        String publicKey = RECIPIENT.publicKeyCode();
        assertEquals(1895, publicKey.length());
        assertEquals(64, RECIPIENT.privateKeyBytes().length);
        assertTrue(PqcQr.isRecipientCode(publicKey));
        assertFalse(PqcQr.isCandidate(publicKey));
        String fingerprint = PqcQr.recipientFingerprint(publicKey);
        assertTrue(fingerprint.matches("[A-F0-9]{8}(?:-[A-F0-9]{8}){7}"));
        assertNotEquals(fingerprint, PqcQr.recipientFingerprint(PqcQr.generateRecipientKeys().publicKeyCode()));
    }

    @Test
    public void encryptedMessageRoundTripsWithoutChangingUtf8() throws GeneralSecurityException {
        assertEquals(2458, MESSAGE.length());
        assertTrue(PqcQr.isCandidate(MESSAGE));
        assertFalse(PqcQr.isRecipientCode(MESSAGE));
        assertNotEquals(MESSAGE, PqcQr.encrypt(TEXT_VALUE, TEXT, PASSWORD.toCharArray(), RECIPIENT.publicKeyCode()));
        SecureQr.Decoded decoded = PqcQr.decrypt(MESSAGE, PASSWORD.toCharArray(), RECIPIENT.privateKeyBytes());
        assertEquals(TEXT_VALUE, decoded.getText());
        assertEquals(TEXT, decoded.getType());
    }

    @Test
    public void linkRoundTripsVerbatim() throws GeneralSecurityException {
        String url = "HTTPS://example.org:8443/A%20B?x=y#Location";
        String message = PqcQr.encrypt(url, LINK, PASSWORD.toCharArray(), RECIPIENT.publicKeyCode());
        SecureQr.Decoded decoded = PqcQr.decrypt(message, PASSWORD.toCharArray(), RECIPIENT.privateKeyBytes());
        assertEquals(url, decoded.getText());
        assertEquals(LINK, decoded.getType());
    }

    @Test
    public void acceptsTheExactUtf8Limits() throws GeneralSecurityException {
        String text = "\ud83d\udc31".repeat(100);
        char[] password = "\u00e9".repeat(128).toCharArray();
        String message = PqcQr.encrypt(text, TEXT, password, RECIPIENT.publicKeyCode());
        assertEquals(text, PqcQr.decrypt(message, password, RECIPIENT.privateKeyBytes()).getText());
    }

    @Test
    public void rejectsInvalidContentAndPassword() {
        String publicKey = RECIPIENT.publicKeyCode();
        char[] password = PASSWORD.toCharArray();
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("", TEXT, password, publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("\ud83d\udc31".repeat(101), TEXT, password, publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("x", TEXT, "\u00e9".repeat(129).toCharArray(), publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("x\ud800", TEXT, password, publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("x", TEXT, new char[] {'\udc00'}, publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("x", TEXT, new char[0], publicKey));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.encrypt("javascript:alert(1)", LINK, password, publicKey));
    }

    @Test
    public void wrongRecipientAndWrongPasswordBothFailAuthentication() {
        byte[] otherPrivateKey = PqcQr.generateRecipientKeys().privateKeyBytes();
        assertThrows(AEADBadTagException.class, () -> PqcQr.decrypt(MESSAGE, PASSWORD.toCharArray(), otherPrivateKey));
        assertThrows(AEADBadTagException.class,
                () -> PqcQr.decrypt(MESSAGE, PASSWORD.trim().toCharArray(), RECIPIENT.privateKeyBytes()));
    }

    @Test
    public void rejectsTamperedClearHeaderAndCiphertext() {
        for (int position : new int[] {0, 29, 90, 2330}) { // salt, nonce, ML-KEM encapsulation, ciphertext
            String modified = changeSymbol(MESSAGE, position);
            assertTrue(PqcQr.isCandidate(modified));
            assertThrows(AEADBadTagException.class,
                    () -> PqcQr.decrypt(modified, PASSWORD.toCharArray(), RECIPIENT.privateKeyBytes()));
        }
    }

    @Test
    public void rejectsWrongLengthsNoncanonicalBase32AndInvalidKemPublicKey() {
        for (String invalid : new String[] {null, MESSAGE.substring(1), MESSAGE + "=",
                "a" + MESSAGE.substring(1), MESSAGE.substring(0, MESSAGE.length() - 1) + "B"}) {
            assertFalse(PqcQr.isCandidate(invalid));
            assertThrows(IllegalArgumentException.class, () -> PqcQr.decrypt(invalid, PASSWORD.toCharArray(), RECIPIENT.privateKeyBytes()));
        }
        String publicKey = RECIPIENT.publicKeyCode();
        assertFalse(PqcQr.isRecipientCode(publicKey.substring(1)));
        assertFalse(PqcQr.isRecipientCode(publicKey.substring(0, publicKey.length() - 1) + "B"));
        assertFalse(PqcQr.isRecipientCode("7".repeat(1894) + "Y"));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.decrypt(MESSAGE, PASSWORD.toCharArray(), new byte[63]));
    }

    @Test
    public void rejectsPreviouslyIssuedLegacyQr() {
        assertFalse(PqcQr.isCandidate(SecureQrTest.LEGACY_CODE));
        assertFalse(PqcQr.isRecipientCode(SecureQrTest.LEGACY_CODE));
        assertThrows(IllegalArgumentException.class,
                () -> PqcQr.decrypt(SecureQrTest.LEGACY_CODE, PASSWORD.toCharArray(), RECIPIENT.privateKeyBytes()));
        assertThrows(IllegalArgumentException.class, () -> QrSymbol.encode(SecureQrTest.LEGACY_CODE));
    }

    private static String changeSymbol(String code, int position) {
        char replacement = code.charAt(position) == 'A' ? 'B' : 'A';
        return code.substring(0, position) + replacement + code.substring(position + 1);
    }
}
