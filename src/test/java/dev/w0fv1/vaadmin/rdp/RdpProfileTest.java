package dev.w0fv1.vaadmin.rdp;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RdpProfileTest {
    @Test void removesInvisibleCharactersAtTheAddressBoundary() {
        assertEquals("192.0.2.1", new RdpProfile(" \u200B\u200B192.0.2.1\uFEFF\u200B", 3389, "", "", 1280, 800).host());
        var bytes = "full address:s:\uFEFF[2001:db8::1]:3390\u200B".getBytes(StandardCharsets.UTF_8);
        assertEquals("2001:db8::1", RdpProfile.parse(bytes).host());
        assertEquals(3390, RdpProfile.parse(bytes).port());
        var ipv4 = "full address:s:192.0.2.1\u200B:3390".getBytes(StandardCharsets.UTF_8);
        assertEquals("192.0.2.1", RdpProfile.parse(ipv4).host());
    }

    @Test void removesZeroWidthCharactersAnywhereInTheAddress() {
        assertEquals("192.0.2.1", RdpProfile.cleanHostInput("192\u200B.0\u200C.2\u200D.1\u2060\uFEFF"));
        assertEquals("192.0.2.1", RdpProfile.normalizeHost(" 192.0.\u200B2.1 "));
        var profile = RdpProfile.parse("full address:s:[2001:\u200Ddb8::1]:3\uFEFF390".getBytes(StandardCharsets.UTF_8));
        assertEquals("2001:db8::1", profile.host());
        assertEquals(3390, profile.port());
    }

    @Test void rejectsEmbeddedWhitespaceAndBidirectionalControlCharacters() {
        for (String input : new String[]{"192.0. 2.1", "192.0.\u202E2.1"}) {
            var error = assertThrows(IllegalArgumentException.class, () -> RdpProfile.normalizeHost(input));
            assertTrue(error.getMessage().contains("不可见字符"));
        }
    }

    @Test void importsWindowsProfileWithIpv6AndUnicode() {
        var bytes = ("\uFEFFfull address:s:[2001:db8::1]:3390\r\nusername:s:用户\r\n"
                + "desktopwidth:i:1560\r\ndesktopheight:i:1040").getBytes(StandardCharsets.UTF_16LE);
        var profile = RdpProfile.parse(bytes);
        assertEquals("2001:db8::1", profile.host());
        assertEquals(3390, profile.port());
        assertEquals("用户", profile.username());
        assertEquals(1560, profile.width());
        assertEquals(1040, profile.height());
    }

    @Test void rejectsInvalidPortAndMissingAddress() {
        for (String input : new String[]{"full address:s:host:65536", "username:s:alone"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> RdpProfile.parse(input.getBytes(StandardCharsets.UTF_8)));
        }
    }
}
