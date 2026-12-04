package com.secureqr.core;

import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;

public class OrganizationStoreCodecTest {
    private final SecretKey key = new SecretKeySpec(new byte[32], "AES");

    // The legacy fixture uses the original v1 AAD directly, independently of the new codec.
    private String legacy(String name, byte[] seed) throws Exception {
        String code = PqcQr.publicKeyCode(seed);
        String encodedName = Base64.getEncoder().withoutPadding()
                .encodeToString(name.getBytes(StandardCharsets.UTF_8));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, new byte[12]));
        cipher.updateAAD(("XQR/organization-storage/v1:" + encodedName + ":" + code)
                .getBytes(StandardCharsets.US_ASCII));
        byte[] wrapped = new byte[92];
        System.arraycopy(cipher.doFinal(seed), 0, wrapped, 12, 80);
        return encodedName + ":" + code + ":"
                + Base64.getEncoder().withoutPadding().encodeToString(wrapped);
    }

    private byte[] seed(int value) {
        byte[] seed = new byte[64];
        Arrays.fill(seed, (byte) value);
        return seed;
    }

    private String authenticatedCollection(String body) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, new byte[12]));
        cipher.updateAAD("XQR/organization-list/v2".getBytes(StandardCharsets.US_ASCII));
        byte[] ciphertext = cipher.doFinal(body.getBytes(StandardCharsets.US_ASCII));
        byte[] wrapped = new byte[ciphertext.length + 12];
        System.arraycopy(ciphertext, 0, wrapped, 12, ciphertext.length);
        return Base64.getEncoder().withoutPadding().encodeToString(wrapped);
    }

    @Test public void migrationRetainsOriginalGisRecordAndKeyAfterRestart() throws Exception {
        byte[] seed = seed(1);
        String original = legacy("GIS", seed);
        OrganizationStoreCodec.Snapshot migrated = OrganizationStoreCodec.migrateLegacy(original);
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(migrated, key), key);
        assertEquals(original, restarted.legacyRecord());
        assertEquals(original, restarted.records().get(0).encoded());
        assertEquals("GIS", restarted.records().get(0).name());
        assertArrayEquals(seed, OrganizationStoreCodec.unwrap(restarted.records().get(0), key));
    }

    @Test public void duplicateJoinKeepsOriginalNameAndWrappedRecord() throws Exception {
        String original = legacy("GIS", seed(2));
        OrganizationStoreCodec.Snapshot snapshot = OrganizationStoreCodec.migrateLegacy(original);
        OrganizationStoreCodec.Record duplicate = OrganizationStoreCodec.wrap("Other name", seed(2), key);
        OrganizationStoreCodec.Snapshot joined = snapshot.append(duplicate);
        assertEquals(1, joined.records().size());
        assertEquals(original, joined.records().get(0).encoded());
        assertEquals(snapshot.records().get(0).id(), duplicate.id());
    }

    @Test public void sameNameWithDistinctKeysRemainsSeparateAfterRestart() throws Exception {
        OrganizationStoreCodec.Snapshot snapshot = OrganizationStoreCodec.migrateLegacy(legacy("GIS", seed(3)))
                .append(OrganizationStoreCodec.wrap("GIS", seed(4), key));
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(snapshot, key), key);
        assertEquals(2, restarted.records().size());
        assertNotEquals(restarted.records().get(0).id(), restarted.records().get(1).id());
        assertArrayEquals(seed(3), OrganizationStoreCodec.unwrap(restarted.records().get(0), key));
        assertArrayEquals(seed(4), OrganizationStoreCodec.unwrap(restarted.records().get(1), key));
    }

    @Test public void changedLegacyNameIsRejectedByOriginalAuthentication() throws Exception {
        String original = legacy("GIS", seed(5));
        String changed = "QUJD" + original.substring(original.indexOf(':'));
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.unwrap(OrganizationStoreCodec.parseRecord(changed), key));
    }

    @Test public void damagedCollectionAndWrongDeviceKeyNeverFallBackToEmpty() throws Exception {
        String value = OrganizationStoreCodec.seal(
                OrganizationStoreCodec.migrateLegacy(legacy("GIS", seed(6))), key);
        byte[] damaged = Base64.getDecoder().decode(value);
        damaged[damaged.length - 1] ^= 1;
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(Base64.getEncoder().encodeToString(damaged), key));
        byte[] otherKey = new byte[32];
        otherKey[0] = 1;
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(value, new SecretKeySpec(otherKey, "AES")));
    }

    @Test public void malformedLegacyRecordNeverBecomesAnEmptySnapshot() throws Exception {
        String valid = legacy("GIS", seed(7));
        assertThrows(IllegalArgumentException.class, () -> OrganizationStoreCodec.migrateLegacy(""));
        assertThrows(IllegalArgumentException.class,
                () -> OrganizationStoreCodec.migrateLegacy("/w:" + valid.split(":")[1] + ":" + valid.split(":")[2]));
        assertThrows(IllegalArgumentException.class,
                () -> OrganizationStoreCodec.migrateLegacy(valid.substring(0, valid.length() - 4)));
    }

    @Test public void sixtyFifthKeyIsRejectedButDuplicateAtCapacityIsIdempotent() throws Exception {
        OrganizationStoreCodec.Snapshot snapshot = OrganizationStoreCodec.empty();
        for (int i = 0; i < 64; i++) snapshot = snapshot.append(OrganizationStoreCodec.wrap("Institution", seed(i), key));
        OrganizationStoreCodec.Snapshot full = snapshot;
        assertEquals(64, full.append(OrganizationStoreCodec.wrap("Renamed", seed(0), key)).records().size());
        assertThrows(IllegalStateException.class,
                () -> full.append(OrganizationStoreCodec.wrap("Institution", seed(64), key)));
    }

    @Test public void idIsCompleteSha256OfPublicKeyIndependentOfName() throws Exception {
        OrganizationStoreCodec.Record record = OrganizationStoreCodec.parseRecord(legacy("GIS", seed(8)));
        byte[] rawKey = SecureQr.decodeBase32(record.publicCode(), 1184);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawKey);
        StringBuilder expected = new StringBuilder();
        for (byte value : digest) expected.append(String.format("%02x", value & 0xff));
        assertEquals(expected.toString(), record.id());
        assertEquals(record.id(), OrganizationStoreCodec.wrap("Another institution", seed(8), key).id());
    }

    @Test public void authenticatedButMalformedCollectionCannotDropOrDuplicateInstitutions() throws Exception {
        String record = legacy("GIS", seed(9));
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(authenticatedCollection("XQR/organization-list/v2\n-"), key));
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(authenticatedCollection(
                        "XQR/organization-list/v2\n-\n" + record + "\n" + record), key));
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(authenticatedCollection(
                        "XQR/organization-list/v2\nwrong-legacy-reference\n" + record), key));
    }

    @Test public void unicodeWhitespaceNameCannotBeMigrated() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> OrganizationStoreCodec.migrateLegacy(legacy("\u00a0", seed(10))));
    }

    @Test public void removeOtherInstitutionPreservesLegacyAndRemainingKeysWithoutMutatingOriginal() throws Exception {
        String originalLegacy = legacy("GIS", seed(13));
        OrganizationStoreCodec.Record removed = OrganizationStoreCodec.wrap("Remove", seed(14), key);
        OrganizationStoreCodec.Record retained = OrganizationStoreCodec.wrap("Retain", seed(15), key);
        OrganizationStoreCodec.Snapshot original = OrganizationStoreCodec.migrateLegacy(originalLegacy)
                .append(removed).append(retained);
        OrganizationStoreCodec.Snapshot updated = original.remove(removed.id());
        assertEquals(3, original.records().size());
        assertEquals(removed.encoded(), original.records().get(1).encoded());
        assertEquals(2, updated.records().size());
        assertEquals(originalLegacy, updated.legacyRecord());
        assertEquals(originalLegacy, updated.records().get(0).encoded());
        assertEquals(retained.encoded(), updated.records().get(1).encoded());
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(updated, key), key);
        assertEquals(originalLegacy, restarted.legacyRecord());
        assertEquals(originalLegacy, restarted.records().get(0).encoded());
        assertEquals(retained.encoded(), restarted.records().get(1).encoded());
        assertArrayEquals(seed(13), OrganizationStoreCodec.unwrap(restarted.records().get(0), key));
        assertArrayEquals(seed(15), OrganizationStoreCodec.unwrap(restarted.records().get(1), key));
    }

    @Test public void removeLegacyInstitutionClearsLegacyReferenceAndPreservesOtherRecord() throws Exception {
        OrganizationStoreCodec.Record retained = OrganizationStoreCodec.wrap("Retain", seed(16), key);
        OrganizationStoreCodec.Snapshot original = OrganizationStoreCodec.migrateLegacy(legacy("GIS", seed(17)))
                .append(retained);
        OrganizationStoreCodec.Snapshot updated = original.remove(original.records().get(0).id());
        assertNotNull(original.legacyRecord());
        assertEquals(2, original.records().size());
        assertNull(updated.legacyRecord());
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(updated, key), key);
        assertNull(restarted.legacyRecord());
        assertEquals(1, restarted.records().size());
        assertEquals(retained.encoded(), restarted.records().get(0).encoded());
        assertArrayEquals(seed(16), OrganizationStoreCodec.unwrap(restarted.records().get(0), key));
    }

    @Test public void removalRejectsInvalidAndUnknownExactIds() throws Exception {
        OrganizationStoreCodec.Snapshot snapshot = OrganizationStoreCodec.migrateLegacy(legacy("GIS", seed(18)));
        String id = snapshot.records().get(0).id();
        String unknownId = OrganizationStoreCodec.wrap("Unknown", seed(19), key).id();
        String[] rejected = {null, "", "GIS", id.substring(1), " " + id, id + " ",
                id.toUpperCase(java.util.Locale.ROOT), unknownId};
        for (String invalidId : rejected) {
            assertThrows(IllegalArgumentException.class, () -> snapshot.remove(invalidId));
        }
        assertThrows(IllegalArgumentException.class, () -> OrganizationStoreCodec.empty().remove(id));
        assertEquals(1, snapshot.records().size());
        assertNotNull(snapshot.legacyRecord());
    }

    @Test public void deletingLastInstitutionSurvivesRestartAndCanEnrollAgain() throws Exception {
        OrganizationStoreCodec.Snapshot original = OrganizationStoreCodec.migrateLegacy(legacy("GIS", seed(20)));
        OrganizationStoreCodec.Snapshot deleted = original.remove(original.records().get(0).id());
        assertTrue(deleted.records().isEmpty());
        assertNull(deleted.legacyRecord());
        assertEquals(1, original.records().size());
        String sealed = OrganizationStoreCodec.seal(deleted, key);
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(sealed, key);
        assertTrue(restarted.records().isEmpty());
        assertNull(restarted.legacyRecord());
        OrganizationStoreCodec.Record record = OrganizationStoreCodec.wrap("New institution", seed(21), key);
        OrganizationStoreCodec.Snapshot enrolled = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(restarted.append(record), key), key);
        assertEquals(1, enrolled.records().size());
        assertEquals(record.encoded(), enrolled.records().get(0).encoded());
        assertArrayEquals(seed(21), OrganizationStoreCodec.unwrap(enrolled.records().get(0), key));
    }

    @Test public void authenticatedEmptyCollectionSurvivesRestartAndCanEnrollAgain() throws Exception {
        String sealed = OrganizationStoreCodec.seal(OrganizationStoreCodec.empty(), key);
        OrganizationStoreCodec.Snapshot restarted = OrganizationStoreCodec.open(sealed, key);
        assertTrue(restarted.records().isEmpty());
        assertNull(restarted.legacyRecord());
        OrganizationStoreCodec.Record record = OrganizationStoreCodec.wrap("New institution", seed(11), key);
        OrganizationStoreCodec.Snapshot enrolled = OrganizationStoreCodec.open(
                OrganizationStoreCodec.seal(restarted.append(record), key), key);
        assertEquals(1, enrolled.records().size());
        assertEquals(record.encoded(), enrolled.records().get(0).encoded());
        assertArrayEquals(seed(11), OrganizationStoreCodec.unwrap(enrolled.records().get(0), key));
    }

    @Test public void emptyCollectionRequiresExactAuthenticatedSentinel() throws Exception {
        OrganizationStoreCodec.Snapshot empty = OrganizationStoreCodec.open(
                authenticatedCollection("XQR/organization-list/v2\n-\n!empty"), key);
        assertTrue(empty.records().isEmpty());
        String record = legacy("GIS", seed(12));
        String[] malformed = {
                "XQR/organization-list/v2\n-",
                "XQR/organization-list/v2\n-\n",
                "XQR/organization-list/v2\n-\n!empty\n",
                "XQR/organization-list/v2\n-\n!empty\n" + record,
                "XQR/organization-list/v2\n" + OrganizationStoreCodec.parseRecord(record).id() + "\n!empty",
                "XQR/organization-list/v2\n-\n!EMPTY"
        };
        for (String body : malformed) {
            assertThrows(GeneralSecurityException.class,
                    () -> OrganizationStoreCodec.open(authenticatedCollection(body), key));
        }
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open("XQR/organization-list/v2\n-\n!empty", key));
        String sealed = authenticatedCollection("XQR/organization-list/v2\n-\n!empty");
        byte[] damaged = Base64.getDecoder().decode(sealed);
        damaged[damaged.length - 1] ^= 1;
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(Base64.getEncoder().encodeToString(damaged), key));
        byte[] wrongKey = new byte[32];
        wrongKey[0] = 1;
        assertThrows(GeneralSecurityException.class,
                () -> OrganizationStoreCodec.open(sealed, new SecretKeySpec(wrongKey, "AES")));
    }
}
