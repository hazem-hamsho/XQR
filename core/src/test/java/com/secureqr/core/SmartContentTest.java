package com.secureqr.core;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public class SmartContentTest {
    @Test public void exactHttpUrlUsesExistingLinkWireType() {
        assertEquals(SecureQr.ContentType.LINK, SmartContent.typeOf("https://example.org/path?q=1#part"));
        assertEquals(SecureQr.ContentType.LINK, SmartContent.typeOf("HTTP://example.org"));
        assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf("See https://example.org"));
        assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf(" https://example.org "));
        assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf("www.example.org"));
        assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf("example.org/path"));
    }

    @Test public void exactWholeHttpUrlRetainsValidPunctuationAndEntireSpan() {
        String[] inputs = {
                "https://example.org/download!", "https://example.org/search?",
                "https://example.org/search?x=1&", "https://example.org/search?x=value!",
                "https://example.org/file.", "http://example.org/path;",
                "https://example.org/path)", "https://example.org/it's"
        };
        for (String text : inputs) {
            assertTrue(text, SecureQr.isValidHttpUrl(text));
            assertEquals(SecureQr.ContentType.LINK, SmartContent.typeOf(text));
            List<SmartContent.Link> links = SmartContent.links(text);
            assertEquals(1, links.size());
            assertLink(text, links.get(0), 0, text, text);
            assertThrows(UnsupportedOperationException.class, () -> links.clear());
        }
    }

    @Test public void exactWholeDomainRetainsValidPunctuationAndEntireSpan() {
        String[] inputs = {"www.example.org/download!", "example.org/download!",
                "www.example.org/search?", "www.example.org/search?x=1&",
                "example.org/search?x=value!", "www.example.org/it's"};
        for (String text : inputs) {
            String target = "https://" + text;
            assertTrue(target, SecureQr.isValidHttpUrl(target));
            assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf(text));
            List<SmartContent.Link> links = SmartContent.links(text);
            assertEquals(1, links.size());
            assertLink(text, links.get(0), 0, text, target);
        }
    }

    @Test public void nullEmptyAndPlainTextHaveNoLinks() {
        for (String text : new String[] {null, "", "ordinary text", "نص عربي", "user@example.org"}) {
            assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf(text));
            assertTrue(SmartContent.links(text).isEmpty());
        }
    }

    @Test public void mixedContentReturnsMultipleOriginalSpansAndNormalizedTargets() {
        String text = "Read https://example.org/a, then www.example.net/help!";
        List<SmartContent.Link> links = SmartContent.links(text);
        assertEquals(2, links.size());
        assertLink(text, links.get(0), 5, "https://example.org/a", "https://example.org/a");
        assertLink(text, links.get(1), 33, "www.example.net/help", "https://www.example.net/help");
        assertEquals("Read https://example.org/a, then www.example.net/help!", text);
        assertThrows(UnsupportedOperationException.class, () -> links.clear());
    }

    @Test public void arabicSurroundingTextAndEmojiUseUtf16Offsets() {
        String text = "😀 مرحبا (https://example.org/مسار)، ثم www.example.net.";
        List<SmartContent.Link> links = SmartContent.links(text);
        assertEquals(2, links.size());
        assertLink(text, links.get(0), text.indexOf("https"), "https://example.org/مسار", "https://example.org/مسار");
        assertLink(text, links.get(1), text.indexOf("www"), "www.example.net", "https://www.example.net");
    }

    @Test public void sentencePunctuationAndUnbalancedClosingBracketsStayOutsideLinks() {
        String text = "(https://example.org/a). [https://example.net/b]! {https://example.com/c}؛";
        List<SmartContent.Link> links = SmartContent.links(text);
        assertEquals(3, links.size());
        assertEquals("https://example.org/a", links.get(0).url());
        assertEquals("https://example.net/b", links.get(1).url());
        assertEquals("https://example.com/c", links.get(2).url());
        for (SmartContent.Link link : links) assertEquals(link.url(), text.substring(link.start(), link.end()));
    }

    @Test public void balancedUrlParenthesesRemainPartOfTarget() {
        String text = "See (https://example.org/wiki/Topic_(details)).";
        List<SmartContent.Link> links = SmartContent.links(text);
        assertEquals(1, links.size());
        assertEquals("https://example.org/wiki/Topic_(details)", links.get(0).url());
        assertEquals(links.get(0).url(), text.substring(links.get(0).start(), links.get(0).end()));
    }

    @Test public void bareDomainWholeInputTargetsHttpsWithoutChangingSpan() {
        String[] inputs = {"example.org/path", "example.org", "sub.example.org:8443/a?x=1#b"};
        for (String text : inputs) {
            List<SmartContent.Link> links = SmartContent.links(text);
            assertEquals(1, links.size());
            assertLink(text, links.get(0), 0, text, "https://" + text);
            assertEquals(SecureQr.ContentType.TEXT, SmartContent.typeOf(text));
        }
        assertTrue(SmartContent.links("Mention example.org in text").isEmpty());
    }

    @Test public void credentialsMalformedUrlsAndUnsafeSchemesProduceNoLinks() {
        String[] inputs = {
                "https://user:password@example.org/path", "http://example.org:99999/path",
                "http:///missing", "https://example.org/%zz", "www..example.org",
                "ftp://example.org", "ftp://https://example.org", "javascript:https://example.org",
                "javascript:(https://example.org)", "data:text/plain,https://example.org",
                "mailto:user@www.example.org", "user@www.example.org", "user@example.org/path",
                "https://example.org/a\u0000bad", "https://example.org/a\u007fbad",
                "https://example.org/a\u202ebad", "example.org@evil.org", "example.org:bad/path"
        };
        for (String text : inputs) assertTrue(text, SmartContent.links(text).isEmpty());
    }

    @Test public void invalidTokenDoesNotHideFollowingValidLink() {
        String text = "javascript:https://bad.org https://good.org/a";
        List<SmartContent.Link> links = SmartContent.links(text);
        assertEquals(1, links.size());
        assertLink(text, links.get(0), text.indexOf("https://good"), "https://good.org/a", "https://good.org/a");
    }

    @Test public void largeNonUrlInputTerminatesWithoutProducingLinks() {
        String text = "https".repeat(100000);
        assertTrue(SmartContent.links(text).isEmpty());
    }

    private static void assertLink(String text, SmartContent.Link link, int start, String displayed, String target) {
        assertEquals(start, link.start());
        assertEquals(start + displayed.length(), link.end());
        assertEquals(displayed, text.substring(link.start(), link.end()));
        assertEquals(target, link.url());
    }
}
