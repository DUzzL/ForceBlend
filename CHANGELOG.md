# Changelog

Original mod by Mauro0805. Maintained by Mauro0805 and SasnycoN (valcheffnet).

## Unreleased

- Region files shorter than the 8 KiB header no longer stop preparation. Minecraft creates empty `.mca` files
  regularly, for example for `/locate`, explorer maps, eyes of ender and with pre-generators. Like Minecraft,
  ForceBlend now treats them as regions without chunks, so chunks next to them count as the edge of the terrain.
  Empty files are only logged at debug level. Files between 1 and 8191 bytes get one warning each. Both kinds are
  counted in the summary and are never written, extended or deleted. Any other damage to a region still stops
  preparation safely.
- Fabric and NeoForge servers now log the progress of the mandatory backup about every 10 seconds, with percent,
  size and an estimated remaining time. Before, a large world showed nothing for hours after
  "Creating a complete backup", which looked like a freeze.
- No backup is made when no chunk needs changes. Before, servers in every-open mode wrote a full world ZIP on every
  start even though nothing was written afterwards, and old backups are never removed, so the disk filled up over
  time. This applies to Fabric and NeoForge servers and to the Paper, Purpur and Spigot plugin.
- In once mode, a world that needs no changes is now marked as done on the client too, as on servers. Before, every
  opening scanned the whole world again and asked again.
- Backups no longer fail when the game directory is reached through a symbolic link, for example a launcher
  instance folder moved to another drive. Links above the game directory are resolved first. A linked `backups`
  folder inside the game directory is still refused, and the check that the backup does not overlap the world now
  also compares the resolved paths.
- If preparation on the client stops with an error such as running out of memory, the failure screen now appears.
  Before, the progress screen stayed open for good and no world could be opened until Minecraft was restarted.
- Worlds upgraded from Minecraft 1.17 or older no longer stop the analysis. Chunks the game has not loaded since the
  upgrade keep their coordinates in the old `Level` compound, and ForceBlend reported them as missing coordinates.
  These chunks are still left unchanged for Minecraft's own upgrade, and a misplaced old chunk still stops the run.
- Rewritten region and `.mcc` files keep their file permissions. Before, they ended up readable by their owner only
  (`rw-------`), which locked out other accounts that share the world, such as a server group, a map renderer or a
  backup tool.
- Rewritten `.mcc` files are flushed to disk before the region file that points to them is replaced, as the region
  file itself already was.
- Paper, Purpur and Spigot: `maximum-chunks-per-run` now limits the whole run, as the settings file says. Before, each
  listed world got the full limit, so three worlds could change three times as many chunks.
- The settings file shipped in the plugin JAR said to escape a Windows backslash as a single backslash. It now says
  `\\`.
- The mod no longer prepares a world that another Minecraft instance has open. On a Fabric server it now takes
  Minecraft's world lock for the whole preparation, so a second server started on a world that is already running
  stops before any region file is replaced. On clients it checks the lock before analysing and again before
  writing, and shows that the world is in use.
- Chunks from before 1.18 that Minecraft has already upgraded and is still regenerating below Y=0 keep the blending
  marker Minecraft gave them. ForceBlend treated it as a leftover of its own and removed it, so those chunks lost
  their blending.
- The vertical range written into prepared chunks now follows Minecraft's own format. Light-only sections just
  below and above the world no longer lower `min_section` to -5, which also made ForceBlend rewrite chunks
  Minecraft had already marked. In worlds taller than the default, `max_section` was one section too low.
- Plugin: the command before startup no longer exits with code 0 when `--action prepare` is given but the settings
  file has `preparation-enabled=false`. It used to print that nothing changed and report success, so a startup
  script opened the unprepared world. Without `--action`, `preparation-enabled=false` still skips quietly.
- A backup no longer shows up under its final name as an empty file first. If ForceBlend was killed at exactly that
  moment, a 0-byte ZIP with a valid backup name stayed behind. The archive now appears complete in one step where
  the file system supports hard links.
- The backup folder and the region folder are flushed to disk before the next step relies on them, so a power loss
  right after a run is less likely to leave a world marked as prepared with its old region files. This has no
  effect on Windows.
- When one region cannot be written, regions that are still waiting are no longer started. Before, ForceBlend could
  go on rewriting many more regions before it reported the failure. Regions that are already being written at that
  moment are still completed.
- The mod no longer follows a linked `dimensions` or `region` folder inside a world. With "continue without backup"
  it could rewrite terrain stored somewhere else; with a backup the run already stopped at the link. The plugin
  already refused such worlds. A world folder that is itself reached through a link still works.
- A `forceblend.json` that is empty or cut off no longer counts as "already prepared". ForceBlend only checked that
  the file existed; now it has to contain the completion entry, and an incomplete file is replaced on the next
  successful run. The old `forceblendonce.json` is still accepted as it is.
- Plugin: worlds in different subfolders that share a folder name, such as `a/world` and `b/world`, no longer write
  their backups into the same folder. Their backups now go to `backups/forceblend/a_world/` and
  `backups/forceblend/b_world/`. Worlds directly in the world container keep their backup folder.
- Plugin: `.forceblend-lease-*` folders left next to a world after the preparation was killed are removed the next
  time that world is prepared. Before, they stayed forever.
- The Fabric mod supports Minecraft 26.4. Minecraft 26.4 stores a chunk's generation status as `status` instead of
  `Status`; ForceBlend read only the old name, so in a world saved by 26.4 it found no complete chunks and removed
  Minecraft's own blending marker from them. Both names are read now. The NeoForge mod stays at 1.20.6-26.3.
- The same applies to chunks Minecraft 26.4 has upgraded from an older release. 26.4 stores the target status in
  `retrogen` instead of `below_zero_retrogen` and does this for every upgraded chunk, so after opening an older
  world in 26.4, many chunks around the explored area are in this state.
- The Fabric mod also supports Minecraft 26.4.1. Its chunk format matches 26.4; 26.4.1 only adds a data fixer that
  drops the stored heightmaps of older chunks. ForceBlend already removes the heightmaps of every chunk it changes,
  so both steps lead to the same result. 26.4.2 and later stay rejected until they are checked.

## 1.3.0 - 2026-11-14

### Paper, Purpur and Spigot plugin

- New plugin for Bukkit servers. The same JAR also runs as a command before the server starts, and that is how the
  main world gets prepared, because Minecraft keeps it locked while the server runs.
- Settings and the acceptance switch are in `forceblend-settings-and-acceptance.properties`. The old
  `forceblend-prestart.properties` name still works.
- The options match the mod: once or every-open, a chunk limit per run, processing threads and detailed logging.
  On a server a full backup is always made before any world file changes.
- Preparation runs in a separate process that holds the world's session lock. If the server or that process dies
  halfway, the world is not marked as finished.
- That process gets 512 MiB by default and picks its thread count from the memory and the CPU. Set
  `-Dforceblend.workerHeapMiB` (256 to 4096) to change the memory.
- Paper version names with a build number, like `26.3.build.237`, are read correctly now. Spigot's
  "1.21.11 Unobfuscated" worlds count as 1.21.11.
- The log stays short unless `detailed-logging` is on. Settings mistakes and lock problems get their own messages.
- You can remove the plugin after preparing. Every-open runs and unfinished chunk-limited work just stop.
- Tested once on every Minecraft release from 1.18 to 26.3. Not tested: 1.20.3, 1.21.2 and 26.1, which had no server
  build to test with, and 1.21.9, where Paper itself can hang when the server stops.

### Mods

- No changes for players. The Fabric and NeoForge files are the 1.2.1 mods with the new version number.

## 1.2.1 - 2026-10-25

- Extends the NeoForge file to Minecraft 1.20.6-26.3, retaining Java 21 bytecode and the game's LZ4 library.
- Fixes leftover rollback temporary files on Linux and macOS after a failed write; restored world data was already correct.

## 1.2.0 - 2026-10-25

Combines the ForceBlend 1.1.0 beta workflow with the ForceBlend Once ports.

### World opening and configuration

- Defaults to once-per-world preparation, with optional every-opening mode for later imports and deletions.
- Honors existing `forceblendonce.json` markers; successful current runs record `forceblend.json`.
- Leaves failed runs, worlds without terrain, and chunk-limited unfinished work unmarked as complete.
- Adds native Minecraft analysis, confirmation, progress and completion screens instead of desktop dialogs.
- Shows affected chunks, regions, deferred work, estimated duration and processing progress.
- Provides optional Fabric Mod Menu settings and a properties file for both loaders.
- Supports configurable processing threads, per-opening chunk limits, automatic processing and detailed logs.

### Backups and server support

- Enables full-world backups by default on clients. With that setting disabled, the backup choice stays first and
  preparing without a backup is explicitly labeled risky.
- Stores ZIPs outside the source world in `backups/forceblend/<world>/`; excludes only the root runtime `session.lock`.
- Adds Fabric dedicated-server preparation before world loading, including `--world` and `--universe` handling.
- Requires a completed backup before every dedicated-server application, regardless of the client backup preference.
- Adds a separate NeoForge artifact for Minecraft 26.3 while sharing processing, backup and configuration code.

### Compatibility and fixes

- Extends the declared Fabric target range through Minecraft 26.3. NeoForge targets 26.3 only.
- Replaces the 26.x local-variable-name injection with a signature-based, cancellable world-open hook.
- Handles the screen-access move from Minecraft to Gui in 26.2 and 26.3.
- Defers world opening until after the completion screen tick, avoiding the observed Fabric 1.18.2
  `Screen cannot be null` crash with Fabric Screen API installed.
- Retains complete-chunk eligibility, seven-chunk frontier selection, marker formats, supported compression formats,
  stale-plan validation and per-region recovery safeguards.
- Removes unused frontier bitsets without changing selection or reporting.
- Separates shared sources in `common/` from the Fabric and NeoForge adapters and builds.

### Verification and limits

- Real Fabric 1.18.2 singleplayer testing covers native screens, preparation, `old_noise`, adjacent terrain,
  playing, saving and reopening after the screen-transition fix.
- Earlier dedicated-server comparisons cover Fabric 1.18.2, 1.19.4, 1.20.4, 1.21.11, 26.1.2, 26.2 and 26.3,
  plus NeoForge 26.3. Final-candidate checks are recorded separately by the maintainers.
- Passing results apply to the tested artifacts and environments, not every intermediate version or mod combination.
- Overworld Anvil terrain only. No Nether/End/custom-dimension processing, retroactive terrain smoothing,
  CubicChunks, Forge, snapshot or Paper support is added.

### Updating from ForceBlend Once

Replace the old JAR with the matching Fabric or NeoForge ForceBlend JAR; do not install both.
Keep the existing world marker and backups. Once mode recognizes the old marker and skips preparation.
Use every-opening mode when future topology changes should trigger another analysis.

## 1.1.0-beta.1

Historical ForceBlend beta, separate from the ForceBlend Once 1.1.0 port releases.

- Added read-only pre-analysis, confirmation choices, progress, ETA and configuration.
- Added complete world backups, optional Mod Menu integration, parallel region processing and deterministic limits.
- Added immutable plans, stale-source checks and recoverable external-chunk replacement.
- Used desktop dialogs; native Minecraft screens replace them in 1.2.0.

## 1.0.0

First stable community release. Verified in game on Minecraft 1.18.2 and 26.2.

- Added a multi-version Fabric artifact with version-correct blending markers and spatial frontier detection.
- Limited new markers to complete Overworld chunks near missing or incomplete terrain, leaving deep interiors alone.
- Supported imported islands, deleted cavities, Anvil compression variants and external `.mcc` streams.
- Preserved chunk status and DataVersion, with temporary-file region replacement and idempotent repeat preparation.
- Adopted the MIT license, unrestricted modpack inclusion and community forks, without guaranteed maintenance.

## Earlier prototypes

Earlier builds were proof-of-concept alphas and betas, including local builds with temporary unsuffixed version
numbers. They are not additional stable releases. Successive fixes corrected the 1.18 `old_noise` schema,
removed unsafe partial-chunk markers and replaced seed-only gating with spatial frontier detection.
