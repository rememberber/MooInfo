package com.luoboduner.moo.info.util;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class NetworkLocalStatusFixtureTest {
    @Test void proxyFlagsDoNotExposeHostOrCredentials() {
        var p=NetworkLocalStatus.parseMacProxy("""
            <dictionary> {
              HTTPEnable : 1
              HTTPProxy : fixture.invalid
              HTTPPort : 9674
              HTTPSEnable : 0
              ProxyAutoConfigEnable : 1
              ProxyAutoConfigURLString : https://user:secret@fixture.invalid/proxy.pac
              SOCKSEnable : 0
            }
            """,true);
        assertTrue(p.known());assertTrue(p.environmentPresent());
        assertEquals(List.of("HTTP","PAC"),p.enabled());
        assertFalse(p.toString().contains("secret"));
        assertFalse(NetworkLocalStatus.parseMacProxy("bad response",false).known());
        assertTrue(NetworkLocalStatus.parseMacProxy("<dictionary> {}",false).enabled().isEmpty());
    }
    @Test void addressMaskIsOptInAndTunnelIsOnlyACandidate() {
        assertEquals("Hidden",NetworkLocalStatus.mask("192.0.2.10",false,"Hidden","Unknown"));
        assertEquals("192.0.2.10",NetworkLocalStatus.mask("192.0.2.10",true,"Hidden","Unknown"));
        assertEquals("Unknown",NetworkLocalStatus.mask("",false,"Hidden","Unknown"));
        assertTrue(NetworkLocalStatus.tunnelCandidate("utun4"));
        assertTrue(NetworkLocalStatus.tunnelCandidate("wg0"));
        assertFalse(NetworkLocalStatus.tunnelCandidate("en1"));
    }
}
