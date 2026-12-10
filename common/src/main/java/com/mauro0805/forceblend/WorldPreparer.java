package com.mauro0805.forceblend;

import com.mauro0805.forceblend.backup.BackupCancellationToken;
import com.mauro0805.forceblend.backup.BackupProgress;
import com.mauro0805.forceblend.backup.BackupProgressListener;
import com.mauro0805.forceblend.backup.BackupResult;
import com.mauro0805.forceblend.backup.WorldBackupService;
import com.mauro0805.forceblend.config.ConfigLoadResult;
import com.mauro0805.forceblend.config.ForceBlendConfig;
import com.mauro0805.forceblend.config.ForceBlendConfigStore;
import com.mauro0805.forceblend.config.RunMode;
import com.mauro0805.forceblend.processing.ChunkProcessingEvent;
import com.mauro0805.forceblend.processing.ProcessingOptions;
import com.mauro0805.forceblend.processing.ProcessingPlan;
import com.mauro0805.forceblend.processing.ProcessingProgress;
import com.mauro0805.forceblend.processing.ProcessingProgressListener;
import com.mauro0805.forceblend.processing.ProcessingRegionEvent;
import com.mauro0805.forceblend.processing.ProcessingReport;
import com.mauro0805.forceblend.processing.ShortRegionFile;
import com.mauro0805.forceblend.processing.WorldProcessor;
import com.mauro0805.forceblend.version.SupportedMinecraftVersions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class WorldPreparer {
    public static final Logger LOGGER = LoggerFactory.getLogger("forceblend");
    private static final Path MODERN_OVERWORLD_PATH = Path.of("dimensions", "minecraft", "overworld");
    static final long BACKUP_PROGRESS_INTERVAL_NANOS = 10_000_000_000L;

    private WorldPreparer() {
    }

    /**
     * Finds the directory that holds the Overworld's region folder.
     *
     * @throws IOException if a directory on the way to the region folder is a link. Following it would
     *     rewrite terrain that belongs to a different location, which the world backup would not contain.
     */
    public static Path overworldDirectory(Path worldDirectory) throws IOException {
        Path modernRegion = MODERN_OVERWORLD_PATH.resolve("region");
        rejectLinkedDirectories(worldDirectory, modernRegion);
        if (Files.isDirectory(worldDirectory.resolve(modernRegion), LinkOption.NOFOLLOW_LINKS)) {
            return worldDirectory.resolve(MODERN_OVERWORLD_PATH);
        }
        rejectLinkedDirectories(worldDirectory, Path.of("region"));
        return worldDirectory;
    }

    private static void rejectLinkedDirectories(Path worldDirectory, Path relative) throws IOException {
        Path current = worldDirectory;
        Path expected = null;
        for (Path segment : relative) {
            current = current.resolve(segment);
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            if (expected == null) {
                expected = worldDirectory.toRealPath();
            }
            expected = expected.resolve(segment);
            // The real-path comparison also catches directory junctions, which are not symbolic links.
            if (Files.isSymbolicLink(current) || !current.toRealPath().equals(expected)) {
                throw new IOException("ForceBlend does not follow linked world directories: " + current);
            }
        }
    }

    public static boolean shouldSkip(Path worldDirectory, ForceBlendConfig config) throws IOException {
        return config.runMode() == RunMode.ONCE && WorldPreparationState.isComplete(worldDirectory);
    }

    public static ProcessingPlan analyze(
        String levelId,
        Path worldDirectory,
        String minecraftVersion,
        ForceBlendConfig config,
        ProcessingProgressListener listener
    ) throws IOException {
        int maximumChunks = config.hasChunkLimit()
            ? (int) Math.min(Integer.MAX_VALUE, config.maximumChunksPerRun())
            : ProcessingOptions.UNLIMITED_CHUNKS;
        ProcessingOptions options = new ProcessingOptions(
            config.resolvedProcessingThreads(Runtime.getRuntime().availableProcessors()),
            maximumChunks
        );
        ProcessingPlan plan = WorldProcessor.analyze(
            levelId,
            overworldDirectory(worldDirectory),
            SupportedMinecraftVersions.profileFor(minecraftVersion),
            options,
            listener
        );
        logShortRegionFileSummary(levelId, plan);
        return plan;
    }

    /**
     * Logs one region file shorter than the Anvil header. Empty files are routine and stay at debug level.
     */
    public static void logShortRegionFile(ShortRegionFile file) {
        if (file.empty()) {
            LOGGER.debug("Treating empty region file {} as a region without chunks", file.regionFile());
        } else {
            LOGGER.warn(
                "Region file {} is only {} bytes, shorter than the 8 KiB Anvil header; treating it as a region "
                    + "without chunks like Minecraft does. ForceBlend leaves it unchanged",
                file.regionFile(),
                file.size()
            );
        }
    }

    private static void logShortRegionFileSummary(String levelId, ProcessingPlan plan) {
        if (plan.summary().shortRegionFiles() > 0) {
            LOGGER.info(
                "World '{}': {} empty and {} truncated region files contain no chunks and were left unchanged",
                levelId,
                plan.summary().emptyRegionFiles(),
                plan.summary().truncatedRegionFiles()
            );
        }
    }

    public static ProcessingReport apply(
        ProcessingPlan plan,
        Path worldDirectory,
        Path gameDirectory,
        ForceBlendConfig config,
        boolean backupRequired,
        BackupProgressListener backupListener,
        ProcessingProgressListener progressListener
    ) throws IOException {
        boolean backupWanted = backupRequired || config.automaticBackupEnabled();
        if (backupWanted && plan.summary().discoveredChunks() > 0 && plan.summary().selectedChunks() == 0) {
            // Only regions with selected chunks are rewritten, so the world stays byte-for-byte unchanged.
            LOGGER.info("No chunks in world '{}' need changes; no backup was created", plan.levelId());
        }
        if (backupWanted && plan.summary().selectedChunks() > 0) {
            LOGGER.info("Creating a complete backup for world '{}' before processing", plan.levelId());
            BackupResult backup = new WorldBackupService().createBackup(
                worldDirectory,
                WorldBackupService.defaultBackupRoot(gameDirectory),
                plan.levelId(),
                BackupCancellationToken.NEVER_CANCELLED,
                backupListener
            );
            LOGGER.info(
                "Backup completed for '{}': {} files, {} bytes at {}",
                plan.levelId(),
                backup.files(),
                backup.uncompressedBytes(),
                backup.archive()
            );
        }
        ProcessingReport report = WorldProcessor.apply(plan, progressListener);
        recordCompletion(plan, worldDirectory, config);
        LOGGER.info(
            "ForceBlend completed '{}': {} chunks prepared, {} unsafe markers repaired, {} deferred",
            plan.levelId(),
            report.preparedChunks(),
            report.repairedChunks(),
            plan.summary().deferredChunks()
        );
        return report;
    }

    /**
     * Writes the once-mode completion marker when the plan covered every affected chunk of an existing world.
     *
     * @return whether the marker was written
     */
    public static boolean recordCompletion(
        ProcessingPlan plan,
        Path worldDirectory,
        ForceBlendConfig config
    ) throws IOException {
        if (config.runMode() == RunMode.ONCE
            && plan.summary().discoveredChunks() > 0
            && plan.summary().deferredChunks() == 0) {
            WorldPreparationState.markComplete(worldDirectory);
            return true;
        }
        return false;
    }

    public static Optional<ProcessingReport> prepare(
        String levelId,
        Path worldDirectory,
        Path gameDirectory,
        String minecraftVersion
    ) throws IOException {
        ConfigLoadResult loaded = new ForceBlendConfigStore(ForceBlendConfigStore.defaultPath(gameDirectory))
            .loadOrCreate();
        loaded.warnings().forEach(warning -> LOGGER.warn("ForceBlend config: {}", warning));
        ForceBlendConfig config = loaded.config();
        if (!config.automaticProcessingEnabled()) {
            LOGGER.info("Automatic processing is disabled; skipping world '{}'", levelId);
            return Optional.empty();
        }
        if (shouldSkip(worldDirectory, config)) {
            LOGGER.info("World '{}' is already prepared; once-per-world mode skips it", levelId);
            return Optional.empty();
        }
        ProcessingProgressListener listener = headlessProgress(config.detailedLoggingEnabled());
        ProcessingPlan plan = analyze(levelId, worldDirectory, minecraftVersion, config, listener);
        if (plan.summary().discoveredChunks() == 0) {
            LOGGER.info("No existing Overworld chunks found for '{}'; completion was not recorded", levelId);
            return Optional.empty();
        }
        return Optional.of(apply(
            plan,
            worldDirectory,
            gameDirectory,
            config,
            true,
            headlessBackupProgress(levelId, LOGGER::info, System::nanoTime),
            listener
        ));
    }

    /**
     * Logs the first update, then at most one update per interval, and always the final file. Large worlds can take
     * hours to archive, and without these lines a dedicated server looks frozen after the backup starts.
     */
    static BackupProgressListener headlessBackupProgress(String levelId, Consumer<String> log, LongSupplier nanoTime) {
        long startNanos = nanoTime.getAsLong();
        return new BackupProgressListener() {
            private boolean first = true;
            private long nextLogNanos;

            @Override
            public void onProgress(BackupProgress progress) {
                long now = nanoTime.getAsLong();
                boolean last = progress.completedFiles() == progress.totalFiles();
                if (first || last || now - nextLogNanos >= 0) {
                    first = false;
                    nextLogNanos = now + BACKUP_PROGRESS_INTERVAL_NANOS;
                    log.accept(describeBackupProgress(levelId, progress, now - startNanos));
                }
            }
        };
    }

    static String describeBackupProgress(String levelId, BackupProgress progress, long elapsedNanos) {
        double fraction = progress.totalBytes() == 0
            ? (progress.totalFiles() == 0 ? 1.0 : (double) progress.completedFiles() / progress.totalFiles())
            : (double) progress.completedBytes() / progress.totalBytes();
        String remaining = "unknown";
        if (fraction > 0 && fraction < 1 && elapsedNanos > 0) {
            long remainingSeconds = (long) (elapsedNanos / 1e9 * (1 - fraction) / fraction);
            remaining = formatDuration(remainingSeconds);
        } else if (fraction >= 1) {
            remaining = "0s";
        }
        return String.format(
            Locale.ROOT,
            "ForceBlend backup of '%s': %.1f%% (%d/%d files, %s/%s), about %s remaining",
            levelId,
            fraction * 100,
            progress.completedFiles(),
            progress.totalFiles(),
            formatBytes(progress.completedBytes()),
            formatBytes(progress.totalBytes()),
            remaining
        );
    }

    private static String formatBytes(long bytes) {
        double gibibytes = bytes / (1024.0 * 1024.0 * 1024.0);
        return gibibytes >= 1
            ? String.format(Locale.ROOT, "%.2f GiB", gibibytes)
            : String.format(Locale.ROOT, "%.1f MiB", bytes / (1024.0 * 1024.0));
    }

    private static String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        return minutes > 0 ? minutes + "m " + seconds % 60 + "s" : seconds + "s";
    }

    private static ProcessingProgressListener headlessProgress(boolean detailed) {
        return new ProcessingProgressListener() {
            private long nextProgressNanos;

            @Override
            public void onProgress(ProcessingProgress progress) {
                long now = System.nanoTime();
                if (now >= nextProgressNanos) {
                    LOGGER.info(
                        "ForceBlend {}: {}/{} regions, {} chunks completed, active={}",
                        progress.phase(),
                        progress.completedRegions(),
                        progress.totalRegions(),
                        progress.completedChunks(),
                        progress.activeRegions()
                    );
                    nextProgressNanos = now + 5_000_000_000L;
                }
            }

            @Override
            public boolean detailedEventsEnabled() {
                return detailed;
            }

            @Override
            public void onRegionEvent(ProcessingRegionEvent event) {
                LOGGER.info("ForceBlend region: {}", event);
            }

            @Override
            public void onChunkEvent(ChunkProcessingEvent event) {
                LOGGER.info("ForceBlend chunk: {}", event);
            }

            @Override
            public void onShortRegionFile(ShortRegionFile file) {
                logShortRegionFile(file);
            }
        };
    }
}
