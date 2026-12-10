package com.mauro0805.forceblend;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Makes renames and new entries in a directory durable. */
public final class DirectorySync {
    private DirectorySync() {
    }

    /**
     * Flushes the directory itself to disk. Forcing a file only covers its content; the entry that names it
     * lives in the directory. Directories cannot be opened for this on every platform (Windows refuses), so a
     * failure is ignored.
     */
    public static void force(Path directory) {
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | RuntimeException ignored) {
            // Best effort.
        }
    }
}
