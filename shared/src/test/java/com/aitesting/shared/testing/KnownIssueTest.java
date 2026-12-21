package com.aitesting.shared.testing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.testng.SkipException;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for the known-upstream-issue skip convention. */
@DisplayName("KnownIssue.skipIfUpstream")
class KnownIssueTest {

    private static final String URL = "https://github.com/swagger-api/swagger-petstore/issues/263";

    @Test
    @DisplayName("bug seen: throws SkipException with the exact reason")
    void bugSeen_throwsSkipWithExactReason() {
        SkipException e = assertThrows(SkipException.class,
                () -> KnownIssue.skipIfUpstream(true, URL, "the update saved or a 400",
                        "200 but GET shows the old firstName", "swagger-petstore 1.0.9 (Docker) and the public site"));
        assertEquals("upstream https://github.com/swagger-api/swagger-petstore/issues/263: "
                + "expected the update saved or a 400, actual 200 but GET shows the old firstName. "
                + "Scope: swagger-petstore 1.0.9 (Docker) and the public site", e.getMessage());
    }

    @Test
    @DisplayName("bug not seen: does nothing")
    void bugNotSeen_doesNothing() {
        assertDoesNotThrow(() -> KnownIssue.skipIfUpstream(false, URL, "e", "a", "s"));
    }

    @ParameterizedTest(name = "issueUrl ''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"http://github.com/x/y/issues/1", "github.com/x/y/issues/1", "https://", "  ",
            "ftp://example.com/1", "https://example.com/a b"})
    @DisplayName("a missing or non-https issue URL is rejected, also when the bug is not seen")
    void badUrl_rejected(String url) {
        assertThrows(IllegalArgumentException.class,
                () -> KnownIssue.skipIfUpstream(true, url, "e", "a", "s"));
        assertThrows(IllegalArgumentException.class,
                () -> KnownIssue.skipIfUpstream(false, url, "e", "a", "s"));
    }

    @ParameterizedTest(name = "blank value ''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    @DisplayName("a blank expected, actual or scope is rejected, also when the bug is not seen")
    void blankField_rejected(String blank) {
        for (boolean seen : new boolean[]{true, false}) {
            IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                    () -> KnownIssue.skipIfUpstream(seen, URL, blank, "a", "s"));
            assertEquals("expected must not be blank", e1.getMessage());
            IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                    () -> KnownIssue.skipIfUpstream(seen, URL, "e", blank, "s"));
            assertEquals("actual must not be blank", e2.getMessage());
            IllegalArgumentException e3 = assertThrows(IllegalArgumentException.class,
                    () -> KnownIssue.skipIfUpstream(seen, URL, "e", "a", blank));
            assertEquals("scope must not be blank", e3.getMessage());
        }
    }
}
