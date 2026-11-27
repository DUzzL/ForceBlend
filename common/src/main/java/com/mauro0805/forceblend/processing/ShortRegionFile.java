package com.mauro0805.forceblend.processing;

import java.nio.file.Path;
import java.util.Objects;

/**
 * A region file shorter than the 8 KiB Anvil header. Minecraft treats such files as regions without chunks,
 * so ForceBlend does the same: it reads them during analysis but never writes, extends or deletes them.
 *
 * <p>Zero-byte files are routine (Minecraft creates them while searching for structures, and pre-generators
 * create them in bulk). Files between 1 and 8191 bytes are truncated and worth a warning.
 */
public record ShortRegionFile(Path regionFile, long size) {
    public ShortRegionFile {
        Objects.requireNonNull(regionFile, "regionFile");
        if (size < 0) {
            throw new IllegalArgumentException("Region file size must not be negative");
        }
    }

    /**
     * Whether the file has no bytes at all, as opposed to a truncated header.
     */
    public boolean empty() {
        return size == 0;
    }
}
