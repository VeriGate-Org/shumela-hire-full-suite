package com.arthmatic.shumelahire.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * One definition of "the caller's address".
 *
 * <p>Register #136. This existed twice, character for character, in {@code RateLimitFilter} and
 * {@code PublicJobPostingController}, and the audit trail needed it a third time — at which point
 * the proxy topology becomes a thing that has to be changed in three places and will eventually be
 * changed in two.
 */
class ClientIpTest {

    private MockHttpServletRequest request(String forwarded, String remote) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (forwarded != null) {
            request.addHeader("X-Forwarded-For", forwarded);
        }
        request.setRemoteAddr(remote);
        return request;
    }

    @Test
    @DisplayName("The first X-Forwarded-For entry is the caller, not the edge")
    void firstForwardedEntryWins() {
        // getRemoteAddr behind CloudFront is the edge, which would collapse every caller into one.
        assertEquals("41.13.8.2", ClientIp.of(request("41.13.8.2, 130.176.1.5", "130.176.1.5")));
    }

    @Test
    @DisplayName("Whitespace around the entry is trimmed")
    void entryIsTrimmed() {
        assertEquals("41.13.8.2", ClientIp.of(request("  41.13.8.2 , 130.176.1.5", "130.176.1.5")));
    }

    @Test
    @DisplayName("With no header, the socket address is used")
    void fallsBackToRemoteAddr() {
        assertEquals("10.0.0.7", ClientIp.of(request(null, "10.0.0.7")));
    }

    @Test
    @DisplayName("A blank header is not an address")
    void blankHeaderIsNotAnAddress() {
        assertEquals("10.0.0.7", ClientIp.of(request("   ", "10.0.0.7")));
        assertEquals("10.0.0.7", ClientIp.of(request(" , 130.176.1.5", "10.0.0.7")));
    }

    @Test
    @DisplayName("Nothing at all is null, not an empty string")
    void nothingIsNull() {
        assertNull(ClientIp.of(null));
        assertNull(ClientIp.of(request(null, null)));
        assertNull(ClientIp.of(request(null, "")));
    }

    @Test
    @DisplayName("The two original copies are gone, so there is one definition rather than three")
    void thereIsOnlyOneCopy() throws Exception {
        for (String relative : new String[]{
                "src/main/java/com/arthmatic/shumelahire/security/RateLimitFilter.java",
                "src/main/java/com/arthmatic/shumelahire/controller/PublicJobPostingController.java"}) {
            String source = Files.readString(Path.of(relative));
            assertFalse(source.contains("getHeader(\"X-Forwarded-For\")"),
                    relative + " still parses the header itself; it should call ClientIp");
        }
    }
}
