package com.mauro0805.forceblend;

import java.io.IOException;
import java.nio.file.Path;

/** The world is open in a Minecraft instance, or in another program that takes Minecraft's world lock. */
public final class WorldInUseException extends IOException {
    public WorldInUseException(Path worldDirectory, Throwable cause) {
        super("The world is in use by a running Minecraft instance and was not changed: " + worldDirectory, cause);
    }
}
