package com.secureqr.core;

import static org.junit.Assert.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MaintenanceTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static byte[] png() { return new byte[] {(byte)137,80,78,71,13,10,26,10,1,2,3,4}; }
    @Test public void distinguishesMessageFromInvitationWithoutJoining() {
        assertEquals(QrPayloadKind.MESSAGE, QrPayloadKind.classify(PqcQrTest.MESSAGE));
        byte[] seed=PqcQr.generateRecipientKeys().privateKeyBytes();
        try {
            String invitation=OrganizationEnrollment.encrypt("GIS",seed,"strong enrollment passphrase".toCharArray());
            assertEquals(QrPayloadKind.ENROLLMENT,QrPayloadKind.classify(invitation));
        } finally { java.util.Arrays.fill(seed,(byte)0); }
    }
    @Test public void rejectsUnrelatedLegacyAndNoncanonicalInputs() {
        assertEquals(QrPayloadKind.UNSUPPORTED,QrPayloadKind.classify(null));
        assertEquals(QrPayloadKind.UNSUPPORTED,QrPayloadKind.classify("https://example.org"));
        assertEquals(QrPayloadKind.UNSUPPORTED,QrPayloadKind.classify(PqcQrTest.MESSAGE.toLowerCase()));
        assertEquals(QrPayloadKind.UNSUPPORTED,QrPayloadKind.classify("A".repeat(717)));
    }
    @Test public void artifactSurvivesNewStoreInstance() throws Exception {
        File dir=temp.newFolder(); QrArtifactStore store=new QrArtifactStore(dir);
        String id=store.save(png(),Collections.emptySet());
        assertTrue(id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
        assertArrayEquals(png(),new QrArtifactStore(dir).read(id));
    }
    @Test public void rejectsTraversalAndInvalidArtifacts() throws Exception {
        QrArtifactStore store=new QrArtifactStore(temp.newFolder());
        assertThrows(IOException.class,()->store.read("../membership"));
        assertThrows(IOException.class,()->store.read("00000000-0000-0000-0000-000000000000/../x"));
        assertThrows(IOException.class,()->store.save(new byte[9],Collections.emptySet()));
        byte[] huge=new byte[2*1024*1024+1]; System.arraycopy(png(),0,huge,0,12);
        assertThrows(IOException.class,()->store.save(huge,Collections.emptySet()));
    }
    @Test public void expiresOldArtifactRatherThanRestoringUnboundedData() throws Exception {
        File dir=temp.newFolder(); QrArtifactStore store=new QrArtifactStore(dir);
        String id=store.save(png(),Collections.emptySet());
        assertTrue(new File(dir,id+".png").setLastModified(System.currentTimeMillis()-25L*60*60*1000));
        assertThrows(IOException.class,()->store.read(id));
    }
    @Test public void preservesPendingArtifactAndCapsTheCache() throws Exception {
        File dir=temp.newFolder(); QrArtifactStore store=new QrArtifactStore(dir);
        String retained=store.save(png(),Collections.emptySet());
        for(int i=0;i<20;i++) store.save(png(),Set.of(retained));
        assertArrayEquals(png(),store.read(retained));
        assertTrue(dir.listFiles((d,n)->n.endsWith(".png")).length<=16);
        assertEquals(0,dir.listFiles((d,n)->n.endsWith(".tmp")).length);
    }
    @Test public void detectsCorruptionAndMissingFiles() throws Exception {
        File dir=temp.newFolder(); QrArtifactStore store=new QrArtifactStore(dir);
        String id=store.save(png(),Collections.emptySet());
        Files.write(new File(dir,id+".png").toPath(),new byte[4]);
        assertThrows(IOException.class,()->store.read(id));
        assertThrows(IOException.class,()->store.read("00000000-0000-0000-0000-000000000000"));
    }
}
