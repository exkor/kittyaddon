package com.exkor.kittyaddon.updater;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Puts a downloaded update in place once the game has closed. It runs as its own small Java process, started from the
 * new jar as the game shuts down, because Windows won't let a jar be deleted while the game still has it open.
 * Plain Java with nothing else on the classpath.
 *
 * Arguments: the game's pid, the old jar, the downloaded jar, where the new jar goes.
 */
public final class Swap {
    public static void main(String[] args) throws Exception {
        long pid = Long.parseLong(args[0]);
        Path oldJar = Path.of(args[1]);
        Path download = Path.of(args[2]);
        Path target = Path.of(args[3]);

        ProcessHandle.of(pid).ifPresent(game -> game.onExit().join());
        // The file can stay locked for a moment after the game exits
        // The new jar goes in first, so a failure never leaves you with no KittyAddon at all
        for (int i = 0; i < 120; i++) {
            try {
                // Copied, not moved: this process is running from the download, which keeps it open on Windows
                Files.copy(download, target, StandardCopyOption.REPLACE_EXISTING);
                if (!oldJar.equals(target)) Files.deleteIfExists(oldJar);
                return;
            } catch (Exception e) {
                Thread.sleep(500);
            }
        }
    }
}
