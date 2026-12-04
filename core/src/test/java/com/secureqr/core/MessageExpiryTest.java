package com.secureqr.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class MessageExpiryTest {
    @Test public void authenticatedExpirySurvivesPqcRoundTrip() throws Exception {
        var keys=PqcQr.generateRecipientKeys(); long end=System.currentTimeMillis()+60000;
        String code=PqcQr.encryptExpiring("expiry fixture", SecureQr.ContentType.TEXT,
            "Expiry-fixture-2026!".toCharArray(),keys.publicKeyCode(),end);
        var decoded=PqcQr.decrypt(code,"Expiry-fixture-2026!".toCharArray(),keys.privateKeyBytes());
        assertEquals(end,decoded.getExpiresAtMillis()); assertEquals("expiry fixture",decoded.getText());
    }
    @Test public void exactDeadlineAndPastAreRejectedButLegacyStillOpens() throws Exception {
        byte[] content=new byte[SecureQr.PLAINTEXT_BYTES];
        SecureQr.encodeExpiringContent("hello",SecureQr.ContentType.TEXT,content,1000);
        assertEquals("hello",SecureQr.decodeContentAt(content,999).getText());
        assertThrows(MessageExpiredException.class,()->SecureQr.decodeContentAt(content,1000));
        assertThrows(MessageExpiredException.class,()->SecureQr.decodeContentAt(content,2000));
        SecureQr.encodeContent("legacy",SecureQr.ContentType.TEXT,content);
        assertEquals(0,SecureQr.decodeContentAt(content,2000).getExpiresAtMillis());
    }
    @Test public void expiryPayloadLimitsAndInvalidDeadlineAreRejected() {
        byte[] content=new byte[SecureQr.PLAINTEXT_BYTES];
        assertThrows(IllegalArgumentException.class,()->SecureQr.encodeExpiringContent("x".repeat(393),SecureQr.ContentType.TEXT,content,1000));
        assertThrows(IllegalArgumentException.class,()->SecureQr.encodeExpiringContent("hello",SecureQr.ContentType.TEXT,content,0));
    }
}
