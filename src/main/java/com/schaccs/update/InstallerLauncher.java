package com.schaccs.update;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * Starts the downloaded Windows installer.
 *
 * <p>The installer runs silently so the user does not have to click through
 * the wizard during an in-app update. Inno Setup is configured (see
 * {@code installer.iss}) to launch the installed application again when the
 * silent install completes, as the original user rather than elevated.
 */
public final class InstallerLauncher {

    private InstallerLauncher() {}

    public static Process launch(Path installerPath) throws IOException {
        Path absolute = installerPath.toAbsolutePath();
        Path logFile = updateLogFile();
        Files.createDirectories(logFile.getParent());

        List<String> command = buildCommand(absolute);
        appendLog(logFile, "Starting installer: " + String.join(" ", command));

        ProcessBuilder pb = new ProcessBuilder(command);
        Path parent = absolute.getParent();
        if (parent != null) {
            pb.directory(parent.toFile());
        }
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        return pb.start();
    }

    /** Command line used for a silent install; package-private for tests. */
    static List<String> buildCommand(Path installerPath) {
        return List.of(
                installerPath.toAbsolutePath().toString(),
                "/SILENT",
                "/SUPPRESSMSGBOXES",
                "/NORESTART");
    }

    static Path updateLogFile() {
        return Path.of(System.getProperty("user.home"),
                ".hesabudeskpro", "logs", "update.log");
    }

    private static void appendLog(Path logFile, String message) {
        try {
            Files.writeString(logFile, message + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // Logging must never stop the update itself.
        }
    }
}
