package com.mauro0805.forceblend;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.regex.Pattern;

public final class WorldPreparationState {
    public static final String MARKER_FILE = "forceblend.json";
    public static final String LEGACY_MARKER_FILE = "forceblendonce.json";
    private static final int MAXIMUM_MARKER_BYTES = 4096;
    private static final Pattern COMPLETED = Pattern.compile("\"completed\"\\s*:\\s*true\\b");

    private WorldPreparationState() {
    }

    public static boolean isComplete(Path worldDirectory) throws IOException {
        return hasCompletedMarker(worldDirectory.resolve(MARKER_FILE))
            || hasMarker(worldDirectory.resolve(LEGACY_MARKER_FILE));
    }

    /**
     * The current marker has had the same content since it was introduced, so a file without it is not a
     * marker ForceBlend finished writing. The legacy marker predates that format and only has to exist.
     */
    private static boolean hasCompletedMarker(Path marker) throws IOException {
        if (!hasMarker(marker)) {
            return false;
        }
        byte[] content;
        try (InputStream input = Files.newInputStream(marker, LinkOption.NOFOLLOW_LINKS)) {
            content = input.readNBytes(MAXIMUM_MARKER_BYTES);
        }
        return COMPLETED.matcher(new String(content, StandardCharsets.UTF_8)).find();
    }

    private static boolean hasMarker(Path marker) throws IOException {
        if (!Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        if (Files.isSymbolicLink(marker) || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Unsafe ForceBlend completion marker: " + marker);
        }
        return true;
    }

    public static void markComplete(Path worldDirectory) throws IOException {
        if (!Files.isDirectory(worldDirectory, LinkOption.NOFOLLOW_LINKS)
            || Files.isSymbolicLink(worldDirectory)) {
            throw new IOException("Cannot record completion outside a regular world directory: " + worldDirectory);
        }
        Path marker = worldDirectory.resolve(MARKER_FILE);
        if (hasCompletedMarker(marker)) {
            return;
        }
        Path temporary = Files.createTempFile(worldDirectory, ".forceblend-state-", ".tmp");
        try {
            byte[] json = "{\n  \"schemaVersion\": 1,\n  \"completed\": true\n}\n"
                .getBytes(StandardCharsets.UTF_8);
            try (FileChannel channel = FileChannel.open(
                temporary,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            )) {
                ByteBuffer buffer = ByteBuffer.wrap(json);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            if (hasCompletedMarker(marker)) {
                return;
            }
            // An incomplete marker left behind by an interrupted write is replaced.
            try {
                Files.move(temporary, marker, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, marker, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
