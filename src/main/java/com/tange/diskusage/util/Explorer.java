package com.tange.diskusage.util;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Opens files and folders in the system file manager. Best effort. */
public final class Explorer {

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private Explorer() {
    }

    public static void open(Path path) {
        try {
            if (WINDOWS && Files.isRegularFile(path)) {
                // explorer /select,<path> highlights the file instead of opening it.
                new ProcessBuilder("explorer.exe", "/select," + path.toAbsolutePath()).start();
                return;
            }
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(path.toFile());
            }
        } catch (IOException | UnsupportedOperationException e) {
            // Best effort; nothing to do on failure.
        }
    }
}
