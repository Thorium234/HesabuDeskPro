package com.schaccs.update;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstallerLauncherTest {

    @Test
    void silentInstallCommandAvoidsPromptsAndDoesNotForceARestart() {
        Path installer = Path.of("C:", "Temp", "HesabuDeskPro-Update-1.exe");

        List<String> command = InstallerLauncher.buildCommand(installer);

        assertEquals(installer.toAbsolutePath().toString(), command.get(0));
        assertTrue(command.contains("/SILENT"),
                "the in-app update should not require clicking through the wizard");
        assertTrue(command.contains("/SUPPRESSMSGBOXES"),
                "installer dialogs must not block a silent update");
        assertTrue(command.contains("/NORESTART"),
                "setup must not force a machine restart");
    }
}
