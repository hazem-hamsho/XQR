package com.secureqr.core;

import static org.junit.Assert.*;
import java.security.GeneralSecurityException;
import org.junit.Test;

public class OrganizationEnrollmentTest {
    @Test
    public void enrolledMembersOpenSameMessageWhileAnotherOrganizationCannot() throws Exception {
        byte[] seed = PqcQr.generateRecipientKeys().privateKeyBytes();
        String publicKey = PqcQr.publicKeyCode(seed);
        char[] joinPassword = "enrollment password 2026".toCharArray();
        String invitation = OrganizationEnrollment.encrypt("مؤسسة الاختبار", seed, joinPassword);
        assertEquals(308, invitation.length());
        assertTrue(OrganizationEnrollment.isCandidate(invitation));
        assertFalse(PqcQr.isCandidate(invitation));
        assertNotEquals(invitation, OrganizationEnrollment.encrypt("مؤسسة الاختبار", seed, joinPassword));
        OrganizationEnrollment.Enrollment memberA = OrganizationEnrollment.decrypt(invitation, joinPassword);
        OrganizationEnrollment.Enrollment memberB = OrganizationEnrollment.decrypt(invitation, joinPassword);
        assertEquals("مؤسسة الاختبار", memberA.organizationName());
        assertArrayEquals(seed, memberA.privateKeyBytes());
        char[] password = "a separate message password".toCharArray();
        String message = PqcQr.encrypt("رسالة لجميع الموظفين", SecureQr.ContentType.TEXT, password, publicKey);
        assertEquals("رسالة لجميع الموظفين", PqcQr.decrypt(message, password, memberA.privateKeyBytes()).getText());
        assertEquals("رسالة لجميع الموظفين", PqcQr.decrypt(message, password, memberB.privateKeyBytes()).getText());
        assertThrows(GeneralSecurityException.class, () -> PqcQr.decrypt(
                message, password, PqcQr.generateRecipientKeys().privateKeyBytes()));
        boolean[][] qr = QrSymbol.encode(invitation);
        assertEquals(65, qr.length);
        int scale = 4, size = qr.length * scale;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                pixels[y * size + x] = qr[y / scale][x / scale] ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        assertEquals(invitation, QrSymbol.decodePixels(pixels, size, size));
    }

    @Test
    public void rejectsBadPasswordsTamperingAndMalformedCards() {
        byte[] seed = PqcQr.generateRecipientKeys().privateKeyBytes();
        char[] password = "strong enrollment password".toCharArray();
        String code = OrganizationEnrollment.encrypt("Org", seed, password);
        assertThrows(GeneralSecurityException.class, () -> OrganizationEnrollment.decrypt(code, "wrong".toCharArray()));
        char replacement = code.charAt(100) == 'A' ? 'B' : 'A';
        String changed = code.substring(0, 100) + replacement + code.substring(101);
        assertThrows(GeneralSecurityException.class, () -> OrganizationEnrollment.decrypt(changed, password));
        assertFalse(OrganizationEnrollment.isCandidate(code + "="));
        assertFalse(OrganizationEnrollment.isCandidate(code.substring(0, 307) + "B"));
        assertThrows(IllegalArgumentException.class, () -> OrganizationEnrollment.encrypt("", seed, password));
        assertThrows(IllegalArgumentException.class, () -> OrganizationEnrollment.encrypt("س".repeat(41), seed, password));
        assertThrows(IllegalArgumentException.class, () -> OrganizationEnrollment.encrypt("x\uD800", seed, password));
        assertThrows(IllegalArgumentException.class, () -> OrganizationEnrollment.encrypt("Org", new byte[63], password));
    }

    @Test
    public void supportsExactMaximumUtf8Name() throws Exception {
        byte[] seed = PqcQr.generateRecipientKeys().privateKeyBytes();
        char[] password = "enrollment password".toCharArray();
        String name = "س".repeat(40);
        String code = OrganizationEnrollment.encrypt(name, seed, password);
        assertEquals(name, OrganizationEnrollment.decrypt(code, password).organizationName());
    }
}
