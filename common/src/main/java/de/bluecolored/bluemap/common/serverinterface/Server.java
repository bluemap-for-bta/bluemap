/*
 * This file is part of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) Blue (Lukas Rieger) <https://bluecolored.de>
 * Copyright (c) contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package de.bluecolored.bluemap.common.serverinterface;

import com.github.benmanes.caffeine.cache.Cache;
import de.bluecolored.bluemap.common.debug.DebugDump;
import de.bluecolored.bluemap.core.util.Caches;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.World;
import de.bluecolored.bluemap.core.world.bta.BtaWorld;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface Server {

    Cache<World, Optional<ServerWorld>> SERVER_WORLD_CACHE = Caches.with()
            .weakKeys()
            .weakValues()
            .build();

    /**
     * Returns the version of the game this server is running, used for logging and the version command.
     */
    @DebugDump
    @Nullable String getGameVersion();

    /**
     * Returns the Folder containing the configurations for the plugin
     */
    @DebugDump
    Path getConfigFolder();

    /**
     * Returns the folder used by default for BlueMap's data (render state, logs) when a new core config is written.
     * The default webroot is its "web" subfolder.
     */
    @DebugDump
    default Path getDefaultDataFolder() {
        return Path.of("bluemap");
    }

    /**
     * Returns the folder that contains the mod-jars
     */
    @DebugDump
    Optional<Path> getModsFolder();

    /**
     * Returns the correct {@link ServerWorld} for a {@link World} if there is any.
     */
    default Optional<ServerWorld> getServerWorld(World world) {
        return SERVER_WORLD_CACHE.get(world, w -> {
            if (w instanceof BtaWorld btaWorld) {
                return getLoadedServerWorlds().stream()
                        .filter(serverWorld ->
                                serverWorld.getWorldFolder().toAbsolutePath().normalize()
                                        .equals(btaWorld.getWorldFolder().toAbsolutePath().normalize()) &&
                                        serverWorld.getDimension().equals(btaWorld.getDimension())
                        )
                        .findAny();
            }
            return Optional.empty();
        });
    }

    /**
     * Returns the correct {@link ServerWorld} for any Object if there is any, this should return the correct ServerWorld
     * for any implementation-specific object that represent or identify a world in any way.<br>
     * Used for the API implementation.
     */
    default Optional<ServerWorld> getServerWorld(Object world) {
        if (world instanceof World)
            return getServerWorld((World) world);
        return Optional.empty();
    }

    /**
     * Returns all loaded worlds of this server.
     */
    @DebugDump
    Collection<ServerWorld> getLoadedServerWorlds();

    /**
     * Returns a collection of the states of players that are currently online
     */
    @DebugDump
    Map<UUID, Player> getOnlinePlayers();

    /**
     * Returns a map populated with all blocks that are loaded on this server.
     * The keys are the block-ids, the values are the default BlockStates.
     * Returns null if this information is not available.
     */
    @DebugDump
    @Nullable Map<Key, BlockState> getDefaultBlockstates();

    /**
     * Registers a ServerEventListener, every method of this interface should be called on the specified events
     */
    void registerListener(ServerEventListener listener);

    /**
     * Removes all registered listeners
     */
    void unregisterAllListeners();

}
