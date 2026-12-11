package com.schaccs.update;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the packaging contract the updater relies on: after a silent
 * in-app update, the installer must start the newly installed version again.
 */
class UpdatePackagingTest {

    @Test
    void installerRelaunchesApplicationAfterSilentUpdate() throws IOException {
        Path script = Path.of("installer.iss");
        assertTrue(Files.exists(script), "installer.iss must exist at the project root");

        String content = Files.readString(script);
        String runSection = withoutComments(between(content, "[Run]", "["));
        assertFalse(runSection.contains("skipifsilent"),
                "silent updates would install but never restart the new version");
        assertTrue(runSection.contains("runasoriginaluser"),
                "the restarted app must not inherit administrator rights");
        assertTrue(runSection.contains("{app}\\{#AppExe}"),
                "the installer must launch the installed application");
    }

    private static String withoutComments(String section) {
        return section.lines()
                .filter(line -> !line.stripLeading().startsWith(";"))
                .reduce("", (left, right) -> left + "\n" + right);
    }

    private static String between(String text, String startMarker, String endMarker) {
        int start = text.indexOf(startMarker);
        if (start < 0) return "";
        int bodyStart = start + startMarker.length();
        int end = text.indexOf(endMarker, bodyStart);
        return end < 0 ? text.substring(bodyStart) : text.substring(bodyStart, end);
    }
}
