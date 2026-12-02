package com.mauro0805.forceblend;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Minecraft's own world lock: an exclusive file lock on {@code session.lock} in the world folder, held for as
 * long as a client or server has the world open.
 *
 * <p>Only use this from code that runs before Minecraft locks the world in the same process. File locks belong
 * to the process, and on Linux and macOS closing any channel to the file drops them. Once Minecraft holds the
 * lock in this process, opening the file here again would release it.
 */
public final class WorldSessionLock implements AutoCloseable {
    public static final String FILE_NAME = "session.lock";

    private final FileChannel channel;

    private WorldSessionLock(FileChannel channel) {
        this.channel = channel;
    }

    /**
     * Takes the lock and keeps it until {@link #close()}. A missing lock file is created, as Minecraft does when
     * it opens the world. A world folder that does not exist yet has nothing to protect and is not created.
     *
     * @throws WorldInUseException if another Minecraft instance has the world open
     */
    public static WorldSessionLock acquire(Path worldDirectory) throws IOException {
        if (!Files.isDirectory(worldDirectory)) {
            return new WorldSessionLock(null);
        }
        FileChannel channel = FileChannel.open(
            worldDirectory.resolve(FILE_NAME),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE
        );
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) {
                throw new WorldInUseException(worldDirectory, null);
            }
            return new WorldSessionLock(channel);
        } catch (IOException | RuntimeException exception) {
            try {
                channel.close();
            } catch (IOException cleanup) {
                exception.addSuppressed(cleanup);
            }
            if (exception instanceof OverlappingFileLockException) {
                throw new WorldInUseException(worldDirectory, exception);
            }
            throw exception;
        }
    }

    /**
     * Checks that no Minecraft instance has the world open, without keeping the lock. This is the check Minecraft
     * runs for every entry of the world list. It cannot rule out that the world is opened right afterwards.
     *
     * @throws WorldInUseException if the world is open somewhere
     */
    public static void requireUnused(Path worldDirectory) throws IOException {
        try (FileChannel channel = FileChannel.open(worldDirectory.resolve(FILE_NAME), StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) {
                throw new WorldInUseException(worldDirectory, null);
            }
        } catch (AccessDeniedException | OverlappingFileLockException exception) {
            throw new WorldInUseException(worldDirectory, exception);
        } catch (NoSuchFileException exception) {
            // A world that was never opened has no lock file, so nothing holds it.
        }
    }

    /** Releases the lock. Closing the channel is what releases it; the lock file stays. */
    @Override
    public void close() throws IOException {
        if (channel != null) {
            channel.close();
        }
    }
}
