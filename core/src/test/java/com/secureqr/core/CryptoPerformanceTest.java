package com.secureqr.core;

import static org.junit.Assert.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import org.junit.Test;

/** Generous CI regression guard; timings are not a promise about phone performance. */
public class CryptoPerformanceTest {
    @Test(timeout = 90000) public void pqcMessageAndQrStayWithinRegressionBudget() throws Exception {
        long start = System.nanoTime();
        PqcQr.RecipientKeys keys = PqcQr.generateRecipientKeys();
        double keyMs = ms(start);
        double[] encrypt = new double[3], decrypt = new double[3], qr = new double[3];
        char[] password = "CI-synthetic-only-2026!".toCharArray();
        try {
            for (int i = 0; i < 3; i++) {
                start = System.nanoTime();
                String code = PqcQr.encrypt("XQR performance fixture", SecureQr.ContentType.TEXT, password, keys.publicKeyCode());
                encrypt[i] = ms(start);
                start = System.nanoTime();
                assertEquals("XQR performance fixture", PqcQr.decrypt(code, password, keys.privateKeyBytes()).getText());
                decrypt[i] = ms(start);
                start = System.nanoTime();
                assertTrue(QrSymbol.encodeForLabel(code).length > 0);
                qr[i] = ms(start);
            }
        } finally { Arrays.fill(password, '\0'); Arrays.fill(keys.privateKeyBytes(), (byte) 0); }
        Arrays.sort(encrypt); Arrays.sort(decrypt); Arrays.sort(qr);
        String json = String.format(Locale.ROOT,
            "{\"samples\":3,\"keyGenerationMs\":%.3f,\"encryptMedianMs\":%.3f,\"decryptMedianMs\":%.3f,\"qrMedianMs\":%.3f,\"maxOperationBudgetMs\":10000}%n",
            keyMs, encrypt[1], decrypt[1], qr[1]);
        Path report = Path.of("build/reports/crypto-performance.json");
        Files.createDirectories(report.getParent()); Files.writeString(report, json);
        assertTrue("Key generation exceeded budget", keyMs < 10000);
        assertTrue("Encrypt exceeded budget", encrypt[2] < 10000);
        assertTrue("Decrypt exceeded budget", decrypt[2] < 10000);
        assertTrue("QR encoding exceeded budget", qr[2] < 10000);
    }
    private static double ms(long start) { return (System.nanoTime() - start) / 1_000_000.0; }
}
