package com.mauro0805.forceblend.server;

import com.mauro0805.forceblend.WorldPreparer;
import com.mauro0805.forceblend.WorldSessionLock;
import com.mauro0805.forceblend.processing.ProcessingReport;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

public final class ForceBlendServer implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        FabricLoader loader = FabricLoader.getInstance();
        Path gameDirectory = loader.getGameDir().toAbsolutePath().normalize();
        try {
            Path worldDirectory = ServerWorldPath.resolve(gameDirectory, loader.getLaunchArguments(false));
            String minecraftVersion = loader.getModContainer("minecraft")
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElseThrow(() -> new IllegalStateException("Minecraft version metadata is unavailable"));
            prepareUnopenedWorld(worldDirectory, gameDirectory, minecraftVersion);
        } catch (IOException exception) {
            throw new IllegalStateException("ForceBlend could not safely prepare the server world", exception);
        }
    }

    /**
     * This entry point runs before Minecraft locks the world, so nothing stops it from rewriting a world that
     * another server has open. It takes Minecraft's lock for the whole preparation and releases it again before
     * Minecraft locks the world itself.
     */
    static Optional<ProcessingReport> prepareUnopenedWorld(
        Path worldDirectory,
        Path gameDirectory,
        String minecraftVersion
    ) throws IOException {
        try (WorldSessionLock ignored = WorldSessionLock.acquire(worldDirectory)) {
            return WorldPreparer.prepare(
                worldDirectory.getFileName().toString(),
                worldDirectory,
                gameDirectory,
                minecraftVersion
            );
        }
    }
}
