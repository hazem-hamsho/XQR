package com.secureqr.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.Decoder;
import java.util.Arrays;
import org.junit.Test;

public class QrSymbolTest {
    // Fixed ciphertext from the dense-symbol detector failure; no password or key is included.
    private static final String DETECTION_REGRESSION =
            "UGU3HXPLUSTU3YXEOK6ZRS4X52I6KM4DDUERJRLXNNWH75WTFKRTWDF633GS72IBNANUWIACB3NWO6CBS3S35T56PKSCWKKVPK5W" +
            "YXLPFVQJDDRFTDKK3ZFLWMUUTA3IWCX7BB7HCG4P7Z4YC6XJA6SFUPR2AA5XJA6OGCYZ527JTFYON77MZ2JDRGXPPJ7RCAN6MZKZ" +
            "QZP2DOZOGHAMGVNP3EXQKCGNC7M5AP5YB24OVR6TFTT4YU73MWQZCAEQTSSCMYIND2FQIKTNOEHR5LJVDVZ7GGPBDDLPULTYX5M3" +
            "K4HSYYJ3ZQLW7VJ7PMLOC7KEP6WTKIRNM4MCE3N2QZAUCQ6FS6RDEMH6CUWPP3GMO5ZML5D64YWG4IAD223IK2MMFUVS336E43IP" +
            "JUTOMUSRD6CGEAR6CEFUCYOQ6MXES6GPHMVW4KJBIIGHU2AQ7F3B53DVS3OFWKFBBZ2ASFA2UC5DQHJYUKSDH7UKJUDQSN7OGIPG" +
            "7QOEMIGT76ODPQEHPJHZ5LMDFF6HB35TESL6TOUPZTLU6GDOS2JN63SLPPADBDRDNCLWGCH43YNQJQQ763CYJP3JG4O6LDKIN2JM" +
            "H7GLX5TOMV5XAI2DKIVVI6RLPH2GCRWH32R43NMLDDD3ICUPUUYNX7DRGKVZVPYTOH72RDT6ZI7KZKNY54CS3JUJ5WADF7X76YO4" +
            "YAX2TQC42XHW5QNBVUH3KUQO7ZZK4EMX2RACMSQD5WUQQG2F4RRCJEBDIKHUIUYAQXSIPKJZGWMYIPNLJ332UITI4C7IKFWK7MAK" +
            "53Z54HJRERYOYXZHYFT4X6JNS5C6U4PVLSKPIUOR63V2IOBM6YOUG2YIIHM4U4TU5EVOKHZN7NDRA5QX66QVYJV2QLFMUKIDTSNC" +
            "DILUMXON4TTPWGIHUQLZ6TSXZA5NZQQR5FFEGO5M63NAGCZTXCK7SOCNPRRZRNU22JLKLEQISNTJN6U4JDPGI3C4LQ2DCTI77AKB" +
            "2KMWRX3S53L5FFPG7TFJ5L7MNE5HTBZOAYN5UDEMSCB62RMLKOK4A3XIMBQGOX2Y3MAJBT6KWM72ZKVSM4DP2HFSAFJJ3FCESYV3" +
            "IDKR4OACVDLMMDZSPILIYFGWZSPQ5Q6GAPCKOT7K6KRZEQ357YKT7EA6ZJZ4OF7F5DUL2GMLQKEPUB5DFHHLZXSPARRBQPSMDRQ5" +
            "V554FQCVBA7JD47JZYR3AULTMD7XQOZUA22IVSNKKP6DBUHGLNTLQBZBHXZQNOCR72EJNIMC6CFO3AZBNEAWWSFJI3R5ZVA5XFRF" +
            "VMLZTBYVYPG4HANE23Y3MN6GYULKX3VKWE3PUL72HMI7ZW6H4TRHIV2FGJ3EVIJAKQ2TI2454MGKE2KJV4J4RTYJ4HHDAVUOZ3XL" +
            "63Z7ECDG6VJ7SAIYMM65KTBV7PV425WUH3EAPNPZINOE4NBQGNU22RP5VS6GDEV2SEAS6EQJDOTUNFTRD3GX7DXUJJJDJEVHLRMF" +
            "Q6HBRSIM7IWRBEBV6OIZWMYGOEYVBWCBUNYTR3HFI2LYWHZKUOYOIQJQJKAXJB7MPNFH3HSYXNW2RFWLJHDUXYC644NBVKZYOW2R" +
            "GNDAYCXW3S3I4E3VVCM7SHBFP2RHXICGPBZVDTQIMS5Q3YZADHTO72DGAQSEWHGIZJSKHF3L5MRYBCEQID7SX22QZMCMIMFQNPN3" +
            "R7X2XWTNOUKT4U6EAJF2NA6VO55LLI6E3S7JKPQFF5IGSWM2QO3DVCMZTHDCTSEYBK55ZYP43XD4BK6GCN5YHLHKNFJXWEO5RSIV" +
            "TLDZDMJJE6XBYSZ5UJJNICIOGH6AYWR7NODPIM5ZSXVORG2X6NGA25UN74HFGKY5RYVTZV4AX3HB4DMGQ7OB5JXVPIGGYMNJ3GHU" +
            "3S72DKAREHDZR3ARHGO7BEGXI7KJMNE6WFGFDNTSTT3AVCK3VLLD2PR7LLUJNPS3HYGONA7IAPZWX5IGT3BF4X3MI35VVNWVG725" +
            "JPXRQ2LJEJLCAPMXERCL2EGTGI2VJEJU5CFJMXU2ZVT3G2DCNHZ7VY3B6E7QKEMMYPBSDA6C6SGUIAW3GBTSSYVS4X5BZNAAR4GB" +
            "2H5JSVUXO6F4ZEMNTDLSVDI5R6QZRJILAFJBITBYASOH5QYTRAHRSSULWGFW5IGDUCAFJX52FOMWHWLT3SEIYRY5OI3T7JZG6DH5" +
            "TNZQNBKHYVN3LZN3CPCLJ2U5LZWNQCIUOQCEGQT5TXY46YEDNXHNWXVO5GCHQVYRMZOBPNDMFR2IIYVSU4XXDFCVEEIZHUB7COC5" +
            "Y3S4IGNVEHE6MHTRDBNMAMTTWZDHOYNJMEHCFRCVIAFGBXW6PQWXGP4Q7UXE2KF4HDAVNRDM44TIM6PL3GYSFAJUBUZTKJDJR5SM" +
            "NYWB5YWW23372EEVZGF7HN5RVTA5LHODH7S6UFQ5YNBGO23XVVQ6ARUDYU";

    @Test
    public void exportsVersion34WithFourModuleQuietZone() {
        boolean[][] modules = QrSymbol.encode(PqcQrTest.MESSAGE);
        assertEquals(161, modules.length);
        for (int y = 0; y < modules.length; y++) {
            assertEquals(161, modules[y].length);
            for (int x = 0; x < modules[y].length; x++) {
                if (x < 4 || x >= 157 || y < 4 || y >= 157) {
                    assertFalse(modules[y][x]);
                }
            }
        }
        assertTrue(modules[4][4]);
    }

    @Test
    public void storesPayloadWithLevelMErrorCorrection() throws Exception {
        boolean[][] modules = QrSymbol.encode(PqcQrTest.MESSAGE);
        boolean[][] symbol = new boolean[153][153];
        for (int y = 0; y < symbol.length; y++) {
            System.arraycopy(modules[y + 4], 4, symbol[y], 0, symbol[y].length);
        }
        var decoded = new Decoder().decode(symbol);
        assertEquals("M", decoded.getECLevel());
        assertEquals(PqcQrTest.MESSAGE, decoded.getText());
    }

    @Test
    public void recipientCodeUsesSmallestFittingLevelMSymbol() throws Exception {
        String recipient = PqcQrTest.RECIPIENT.publicKeyCode();
        boolean[][] modules = QrSymbol.encode(recipient);
        assertEquals(145, modules.length);
        boolean[][] symbol = new boolean[137][137];
        for (int y = 0; y < symbol.length; y++) {
            System.arraycopy(modules[y + 4], 4, symbol[y], 0, symbol[y].length);
        }
        var decoded = new Decoder().decode(symbol);
        assertEquals("M", decoded.getECLevel());
        assertEquals(recipient, decoded.getText());
    }

    @Test
    public void decodesArgbAndInvertedRotatedLuminance() {
        boolean[][] modules = QrSymbol.encode(DETECTION_REGRESSION);
        int scale = 4;
        int size = modules.length * scale;
        int[] argb = new int[size * size];
        byte[] rotatedInverted = new byte[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean dark = modules[y / scale][x / scale];
                argb[y * size + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
                rotatedInverted[x * size + (size - 1 - y)] = dark ? (byte) 255 : 0;
            }
        }
        assertEquals(DETECTION_REGRESSION, QrSymbol.decodePixels(argb, size, size));
        assertEquals(DETECTION_REGRESSION, QrSymbol.decodeLuminance(rotatedInverted, size, size));
    }

    @Test
    public void decodesDenseRegressionAtLabelSizesInEveryRotationAndPolarity() {
        boolean[][] modules = QrSymbol.encode(DETECTION_REGRESSION);
        for (int[] dimensions : new int[][] {{328, 328}, {384, 384}, {644, 644}, {384, 328}}) {
            int width = dimensions[0];
            int height = dimensions[1];
            int scale = Math.min(width, height) / modules.length;
            int left = (width - modules.length * scale) / 2;
            int top = (height - modules.length * scale) / 2;
            byte[] image = new byte[width * height];
            Arrays.fill(image, (byte) 255);
            for (int y = 0; y < modules.length * scale; y++) {
                for (int x = 0; x < modules.length * scale; x++) {
                    image[(y + top) * width + x + left] = modules[y / scale][x / scale] ? 0 : (byte) 255;
                }
            }
            for (int quarterTurns = 0; quarterTurns < 4; quarterTurns++) {
                for (boolean inverted : new boolean[] {false, true}) {
                    byte[] input = image.clone();
                    int[] pixels = new int[input.length];
                    for (int i = 0; i < input.length; i++) {
                        if (inverted) {
                            input[i] = (byte) (255 - (input[i] & 255));
                        }
                        pixels[i] = input[i] == 0 ? 0xFF000000 : 0xFFFFFFFF;
                    }
                    String scenario = width + "x" + height + " turns=" + quarterTurns + " inverted=" + inverted;
                    assertEquals(scenario, DETECTION_REGRESSION, QrSymbol.decodeLuminance(input, width, height));
                    assertEquals(scenario, DETECTION_REGRESSION, QrSymbol.decodePixels(pixels, width, height));
                }
                byte[] rotated = new byte[image.length];
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        rotated[x * height + height - 1 - y] = image[y * width + x];
                    }
                }
                image = rotated;
                int previousWidth = width;
                width = height;
                height = previousWidth;
            }
        }
    }

    @Test
    public void scannerReturnsQrDataForCallerToValidate() throws Exception {
        BitMatrix qr = new QRCodeWriter().encode("regular QR", BarcodeFormat.QR_CODE, 128, 128);
        byte[] luminance = new byte[128 * 128];
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                luminance[y * 128 + x] = qr.get(x, y) ? 0 : (byte) 255;
            }
        }
        assertEquals("regular QR", QrSymbol.decodeLuminance(luminance, 128, 128));
    }

    @Test
    public void compactLabelUsesVersion32LevelMByteModeWithoutEci() throws Exception {
        boolean[][] modules = QrSymbol.encodeForLabel(PqcQrTest.MESSAGE);
        assertEquals(153, modules.length);
        boolean[][] symbol = new boolean[145][145];
        for (int y = 0; y < symbol.length; y++) {
            System.arraycopy(modules[y + 4], 4, symbol[y], 0, symbol[y].length);
        }
        var decoded = new Decoder().decode(symbol);
        assertEquals("M", decoded.getECLevel());
        assertEquals(0x40, decoded.getRawBytes()[0] & 0xF0); // BYTE mode first, without an ECI segment.
        assertEquals(1, decoded.getByteSegments().size());
        byte[] transport = decoded.getByteSegments().get(0);
        assertEquals(1537, transport.length);
        assertEquals(0, transport[0]);
        assertArrayEquals(SecureQr.decodeBase32(PqcQrTest.MESSAGE, 1536),
                Arrays.copyOfRange(transport, 1, transport.length));
    }

    @Test
    public void binaryLabelMetadataPreservesZerosHighBytesAndAlphanumericFrames() {
        byte[] frame = new byte[1536];
        for (int i = 0; i < frame.length; i++) {
            frame[i] = (byte) i;
        }
        for (int fixture = 0; fixture < 2; fixture++) {
            String canonical = SecureQr.encodeBase32(frame);
            boolean[][] modules = QrSymbol.encodeForLabel(canonical);
            assertEquals(canonical, QrSymbol.decodePixels(labelPixels(modules, 384), 384, 384));
            Arrays.fill(frame, (byte) 'A'); // Without the transport prefix, ZXing chooses ALPHANUMERIC.
        }
    }

    @Test
    public void binaryLabelRoundTripsRotatedAndInvertedAt384PixelsAndRetainsCryptoWire() throws Exception {
        int side = 384;
        int[] pixels = labelPixels(QrSymbol.encodeForLabel(PqcQrTest.MESSAGE), side);
        for (int quarterTurns = 0; quarterTurns < 4; quarterTurns++) {
            for (boolean inverted : new boolean[] {false, true}) {
                byte[] plane = new byte[pixels.length];
                int[] argb = new int[pixels.length];
                for (int i = 0; i < pixels.length; i++) {
                    boolean dark = pixels[i] == 0xFF000000;
                    if (inverted) {
                        dark = !dark;
                    }
                    argb[i] = dark ? 0xFF000000 : 0xFFFFFFFF;
                    plane[i] = dark ? 0 : (byte) 255;
                }
                String canonical = QrSymbol.decodePixels(argb, side, side);
                assertEquals(PqcQrTest.MESSAGE, canonical);
                assertEquals(PqcQrTest.MESSAGE, QrSymbol.decodeLuminance(plane, side, side));
                assertEquals(PqcQrTest.TEXT_VALUE, PqcQr.decrypt(canonical,
                        PqcQrTest.PASSWORD.toCharArray(), PqcQrTest.RECIPIENT.privateKeyBytes()).getText());
            }
            int[] rotated = new int[pixels.length];
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    rotated[x * side + side - 1 - y] = pixels[y * side + x];
                }
            }
            pixels = rotated;
        }
    }

    @Test
    public void compactLabelFallsBackToExistingEnrollmentAndRecipientEncoding() {
        String enrollment = OrganizationEnrollment.encrypt("Label institution",
                PqcQrTest.RECIPIENT.privateKeyBytes(), "enrollment password".toCharArray());
        for (String canonical : new String[] {enrollment, PqcQrTest.RECIPIENT.publicKeyCode()}) {
            boolean[][] legacy = QrSymbol.encode(canonical);
            boolean[][] label = QrSymbol.encodeForLabel(canonical);
            assertEquals(legacy.length, label.length);
            for (int y = 0; y < legacy.length; y++) {
                assertArrayEquals(legacy[y], label[y]);
            }
        }
    }

    private static int[] labelPixels(boolean[][] modules, int side) {
        int scale = side / modules.length;
        int offset = (side - modules.length * scale) / 2;
        int[] pixels = new int[side * side];
        Arrays.fill(pixels, 0xFFFFFFFF);
        for (int y = 0; y < modules.length * scale; y++) {
            for (int x = 0; x < modules.length * scale; x++) {
                pixels[(y + offset) * side + x + offset] = modules[y / scale][x / scale] ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return pixels;
    }

    @Test
    public void rejectsMalformedOrOversizedRasterInputs() {
        assertNull(QrSymbol.decodePixels(null, 1, 1));
        assertNull(QrSymbol.decodeLuminance(new byte[1], 0, 1));
        assertNull(QrSymbol.decodePixels(new int[5], 2, 2));
        assertNull(QrSymbol.decodeLuminance(new byte[16], Integer.MAX_VALUE, Integer.MAX_VALUE));
        assertNull(QrSymbol.decodePixels(new int[32 * 32], 32, 32));
        assertThrows(IllegalArgumentException.class, () -> QrSymbol.encode("regular QR"));
    }
}
