package com.schaccs.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateDialogTest {

    @Test
    void releaseNotesAreTurnedIntoReadablePlainText() {
        String raw = """
                # What's new

                - **Faster** reports
                - See [the release page](https://example.com)

                ---
                """;

        assertEquals(
                "What's new\n\n\u2022 Faster reports\n\u2022 See the release page",
                UpdateDialog.friendlyNotes(raw));
    }

    @Test
    void missingReleaseNotesUseAFriendlyFallback() {
        String fallback = "No release notes were provided for this update.";
        assertEquals(fallback, UpdateDialog.friendlyNotes(null));
        assertEquals(fallback, UpdateDialog.friendlyNotes(""));
        assertEquals(fallback, UpdateDialog.friendlyNotes("   "));
    }

    @Test
    void veryLongReleaseNotesAreTruncated() {
        String cleaned = UpdateDialog.friendlyNotes("a".repeat(3000));
        assertTrue(cleaned.endsWith("\u2026"));
        assertTrue(cleaned.length() <= 2401);
    }
}
