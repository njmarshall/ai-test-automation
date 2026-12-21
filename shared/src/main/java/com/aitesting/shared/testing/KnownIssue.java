package com.aitesting.shared.testing;

import org.testng.SkipException;

/**
 * Convention for tests that hit a known bug in a system we do not own.
 *
 * <p>A test skips only when it has seen the exact bug signature; otherwise it
 * goes on to assert the correct behavior. Every skip carries an issue link, the
 * expected and actual behavior, and where the bug applies, so a skipped result
 * in the report explains itself. Never use {@code @Test(enabled = false)} for
 * a known issue: a disabled test cannot show that the bug has been fixed.
 */
public final class KnownIssue {

    private KnownIssue() {
    }

    /**
     * Skips the current TestNG test when {@code bugSeen} is true.
     *
     * <p>The arguments are checked on every call, also when the bug is not
     * seen, so a known issue without a link or a full reason fails at once.
     *
     * @param bugSeen  true when the test observed the exact bug signature
     * @param issueUrl https:// link to the upstream issue
     * @param expected the correct behavior
     * @param actual   the behavior the bug causes
     * @param scope    the versions or environments the bug is known in
     * @throws SkipException            when {@code bugSeen} is true, with the reason
     *                                  {@code "upstream <issueUrl>: expected <expected>, actual <actual>. Scope: <scope>"}
     * @throws IllegalArgumentException when {@code issueUrl} is not an https:// URL,
     *                                  or {@code expected}, {@code actual} or {@code scope} is blank
     */
    public static void skipIfUpstream(boolean bugSeen, String issueUrl, String expected, String actual, String scope) {
        if (issueUrl == null || !issueUrl.startsWith("https://") || issueUrl.length() == "https://".length()
                || issueUrl.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("issueUrl must be an https:// URL, but was '" + issueUrl + "'");
        }
        requireText("expected", expected);
        requireText("actual", actual);
        requireText("scope", scope);

        if (bugSeen) {
            throw new SkipException(
                    "upstream " + issueUrl + ": expected " + expected + ", actual " + actual + ". Scope: " + scope);
        }
    }

    private static void requireText(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
