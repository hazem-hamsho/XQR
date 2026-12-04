package com.secureqr.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SecureQrTest {
    // Former password-only envelope, retained for the rejection test.
    static final String LEGACY_CODE = "AAAQEAYEAUDAOCAJBIFQYDIOB4IBCEQTCQKRMFYYDENBX2OF5YOJNKMKET74SORNFJEFFQEY2NCUJILA"
            + "RGFHKUWTYQNJXQO457LU2ZXOXXYIP3FRITTKDSO2EJ5ABKGS2EYS6PNMDFVOMS5KFOJP44T7L5QCPKZ4"
            + "RNHRIIEQWKZNVUWUSOGJ7WLBLVTM7NG6TC76RQOCCG3ORONGJIR6RNMDWDV2736L7SHDHZCV5B7Y4WFR"
            + "2ZJ34EBXYFTKS4373ZL4JO4PQGWU5EYELVALIIXKD46OCNSFG4JWEDXFNEO67C3WZKNCFYLU22TA6RAJ"
            + "CSFHAG4IAOF3PPO3N2JIHTE3DYQ4RCD4BXN7FDBXUUNFHNYFV6BSTR3QQ72SKXNRKC3B3P3RMB6F45FR"
            + "LBSKQSXPX7KW2JMYUPX7CBVIWVB7PHUEOXF5D6CVGZSWQCWHZZWL724LU5WTNSEXV5T3SDW3OXPNFJE5"
            + "WZOYDKJHRBBE32265MJ3HOTJSRJHHJ5HWX23E73Z33BHYLXUP4I4YGWVKLPXMLP7P36RCSUW2LLDIDEX"
            + "A5H2TIB5KVKMADGN77ULF7R3O3PLXLNBWIE5YENMEMJCJFWAX226ZM3ECF2KYNKSNTA7JK5BX3UAZFQG"
            + "INXPDHAPNY3JPHHXQICSSLL4HIF6CKOOACEP2LJFCKZPUUCT7UOMNUMKC5JOTKPI6XD3S3RAJ3NPS";

    @Test
    public void acceptsOnlyHttpUrlsWithUsableHostAndNoCredentials() {
        assertTrue(SecureQr.isValidHttpUrl("http://localhost:8080"));
        assertTrue(SecureQr.isValidHttpUrl("HTTPS://[2001:db8::1]/\u0645\u0633\u0627\u0631"));
        assertTrue(SecureQr.isValidHttpUrl("https://xn--bcher-kva.example/path%20name"));
        for (String invalid : new String[] {null, "//example.org", "https:/p", "https:example.org",
                "https://name@example.org", "https://@example.org", "https://exa mple.org",
                "ftp://example.org", "https://example.org:", "https://example.org:65536",
                " https://example.org", "https://example.org/path\n", "https://example.org\\evil"}) {
            assertFalse(invalid, SecureQr.isValidHttpUrl(invalid));
        }
    }
}
