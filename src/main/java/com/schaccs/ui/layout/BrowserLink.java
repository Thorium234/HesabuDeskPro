package com.schaccs.ui.layout;

import com.schaccs.util.AlertUtil;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;

public final class BrowserLink {

    public static final String RELEASES =
            "https://github.com/sifunabramuel3-ui/HesabuDeskPro/releases";
    public static final String USER_MANUAL =
            "https://github.com/sifunabramuel3-ui/HesabuDeskPro/blob/main/docs/USER_GUIDE.md";
    public static final String DEVELOPER_GUIDE =
            "https://github.com/sifunabramuel3-ui/HesabuDeskPro/blob/main/docs/DEVELOPER_HANDOVER.md";

    private BrowserLink() {
    }

    public static void open(String address) {
        try {
            if (!Desktop.isDesktopSupported()
                    || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                throw new IOException("This computer does not provide a default web browser.");
            }
            Desktop.getDesktop().browse(URI.create(address));
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            AlertUtil.error("Could not open browser",
                    "Open this address in your web browser:\n" + address
                            + "\n\nDetails: " + e.getMessage());
        }
    }
}
