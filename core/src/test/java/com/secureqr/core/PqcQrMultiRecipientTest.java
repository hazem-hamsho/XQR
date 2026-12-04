package com.secureqr.core;

import static com.secureqr.core.SecureQr.ContentType.LINK;
import static com.secureqr.core.SecureQr.ContentType.TEXT;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.crypto.AEADBadTagException;
import org.junit.Test;

public class PqcQrMultiRecipientTest {
    private static final PqcQr.RecipientKeys OTHER = PqcQr.generateRecipientKeys();

    @Test
    public void findsTheSecondInstitutionAndReturnsItsOriginalIndex() throws GeneralSecurityException {
        PqcQr.MatchedDecoded match = PqcQr.decryptAny(PqcQrTest.MESSAGE,
                PqcQrTest.PASSWORD.toCharArray(), Arrays.asList(OTHER.privateKeyBytes(),
                        PqcQrTest.RECIPIENT.privateKeyBytes(), OTHER.privateKeyBytes()));

        assertEquals(1, match.recipientIndex());
        assertEquals(PqcQrTest.TEXT_VALUE, match.decoded().getText());
        assertEquals(TEXT, match.decoded().getType());
    }

    @Test
    public void acceptsSixtyFourInstitutionsAndFindsTheLast() throws GeneralSecurityException {
        List<byte[]> seeds = new ArrayList<>(Collections.nCopies(63, OTHER.privateKeyBytes()));
        seeds.add(PqcQrTest.RECIPIENT.privateKeyBytes());

        PqcQr.MatchedDecoded match = PqcQr.decryptAny(PqcQrTest.MESSAGE,
                PqcQrTest.PASSWORD.toCharArray(), seeds);

        assertEquals(63, match.recipientIndex());
        assertEquals(PqcQrTest.TEXT_VALUE, match.decoded().getText());
    }

    @Test
    public void authenticatesMessagesProducedByTheExistingSingleRecipientApi() throws GeneralSecurityException {
        String url = "HTTPS://example.org:8443/A%20B?x=y#Location";
        char[] password = PqcQrTest.PASSWORD.toCharArray();
        String message = PqcQr.encrypt(url, LINK, password, PqcQrTest.RECIPIENT.publicKeyCode());

        PqcQr.MatchedDecoded match = PqcQr.decryptAny(message, password,
                Collections.singletonList(PqcQrTest.RECIPIENT.privateKeyBytes()));

        assertEquals(0, match.recipientIndex());
        assertEquals(url, match.decoded().getText());
        assertEquals(LINK, match.decoded().getType());
        assertEquals(url, PqcQr.decrypt(message, password,
                PqcQrTest.RECIPIENT.privateKeyBytes()).getText());
    }

    @Test
    public void unrelatedInstitutionsAndWrongPasswordsFailAuthentication() {
        assertThrows(AEADBadTagException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE,
                PqcQrTest.PASSWORD.toCharArray(), Arrays.asList(OTHER.privateKeyBytes(), OTHER.privateKeyBytes())));
        assertThrows(AEADBadTagException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE,
                "incorrect".toCharArray(), Arrays.asList(OTHER.privateKeyBytes(), PqcQrTest.RECIPIENT.privateKeyBytes())));
    }

    @Test
    public void preservesCallerPasswordSeedsAndListOnSuccessAndFailure() throws GeneralSecurityException {
        char[] password = PqcQrTest.PASSWORD.toCharArray();
        char[] originalPassword = password.clone();
        byte[] other = OTHER.privateKeyBytes().clone();
        byte[] recipient = PqcQrTest.RECIPIENT.privateKeyBytes().clone();
        byte[] originalOther = other.clone();
        byte[] originalRecipient = recipient.clone();
        List<byte[]> seeds = Collections.unmodifiableList(Arrays.asList(other, recipient));

        PqcQr.decryptAny(PqcQrTest.MESSAGE, password, seeds);
        assertThrows(AEADBadTagException.class, () -> PqcQr.decryptAny(
                changeSymbol(PqcQrTest.MESSAGE), password, seeds));

        assertArrayEquals(originalPassword, password);
        assertArrayEquals(originalOther, other);
        assertArrayEquals(originalRecipient, recipient);
        assertEquals(2, seeds.size());
    }

    @Test
    public void validatesEverySeedBeforeTryingAnOtherwiseMatchingInstitution() {
        for (byte[] invalid : new byte[][] {null, new byte[0], new byte[63], new byte[65]}) {
            assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE,
                    PqcQrTest.PASSWORD.toCharArray(), Arrays.asList(PqcQrTest.RECIPIENT.privateKeyBytes(), invalid)));
        }
    }

    @Test
    public void rejectsMissingEmptyOrOversizedInstitutionLists() {
        char[] password = PqcQrTest.PASSWORD.toCharArray();
        assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE, password, null));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE, password, Collections.emptyList()));
        assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE, password,
                Collections.nCopies(65, PqcQrTest.RECIPIENT.privateKeyBytes())));
    }

    @Test
    public void rejectsInvalidEnvelopeAndPasswordInputs() {
        List<byte[]> seeds = Collections.singletonList(PqcQrTest.RECIPIENT.privateKeyBytes());
        for (String invalid : new String[] {null, PqcQrTest.MESSAGE.substring(1),
                "a" + PqcQrTest.MESSAGE.substring(1),
                PqcQrTest.MESSAGE.substring(0, PqcQrTest.MESSAGE.length() - 1) + "B"}) {
            assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(invalid,
                    PqcQrTest.PASSWORD.toCharArray(), seeds));
        }
        for (char[] invalid : new char[][] {null, new char[0], new char[] {'\ud800'}, new char[257]}) {
            assertThrows(IllegalArgumentException.class, () -> PqcQr.decryptAny(PqcQrTest.MESSAGE, invalid, seeds));
        }
    }

    private static String changeSymbol(String code) {
        char replacement = code.charAt(2330) == 'A' ? 'B' : 'A';
        return code.substring(0, 2330) + replacement + code.substring(2331);
    }
}
