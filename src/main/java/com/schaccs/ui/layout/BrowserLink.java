package com.schaccs.ui.layout;

import com.schaccs.util.AlertUtil;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class BrowserLink {

    public static final String RELEASES =
            "https://github.com/sifunabramuel3-ui/HesabuDeskPro/releases";
    private static final String[] MANUAL_FILES = {"index.html", "site.css", "site.js"};

    private BrowserLink() {
    }

    public static void open(String address) {
        try {
            browse(URI.create(address));
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            AlertUtil.error("Could not open browser",
                    "Open this address in your web browser:\n" + address
                            + "\n\nDetails: " + e.getMessage());
        }
    }

    public static void openUserManual() {
        openLocalDocumentation("user-guide");
    }

    public static void openDeveloperGuide() {
        openLocalDocumentation("developer-guide");
    }

    private static void openLocalDocumentation(String section) {
        Path manualDirectory = Path.of(System.getProperty("user.home"),
                ".hesabudeskpro", "manual");
        try {
            Files.createDirectories(manualDirectory);
            for (String file : MANUAL_FILES) {
                try (InputStream resource = BrowserLink.class.getResourceAsStream("/manual/" + file)) {
                    if (resource == null) {
                        throw new IOException("Bundled help file is missing: " + file);
                    }
                    Files.copy(resource, manualDirectory.resolve(file),
                            StandardCopyOption.REPLACE_EXISTING);
                }
            }
            browse(URI.create(manualDirectory.resolve("index.html").toUri().toASCIIString()
                    + "#" + section));
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            AlertUtil.error("Could not open local help",
                    "HesabuDeskPro could not prepare the offline help files in:\n"
                            + manualDirectory + "\n\nDetails: " + e.getMessage());
        }
    }

    private static void browse(URI address) throws IOException {
        if (!Desktop.isDesktopSupported()
                || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            throw new IOException("This computer does not provide a default web browser.");
        }
        Desktop.getDesktop().browse(address);
    }
}
