/*
 * This file is part of BlueMap for BTA, an unofficial fork of BlueMap, licensed under the MIT License (MIT).
 *
 * Copyright (c) 2026 BlueMap for BTA contributors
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
package de.bluecolored.bluemap.common.plugin;

import de.bluecolored.bluemap.core.world.bta.BtaResourcePacks;

/**
 * How an admin gets the client-exported resource pack onto the server: the one place the instructions are written,
 * for the console warning and the {@code /bluemap} status notice.
 */
public final class BtaPackSetup {

    /** The pack's file name with the hash left open. */
    public static final String PACK_FILE = BtaResourcePacks.PREFIX + "<hash>" + BtaResourcePacks.SUFFIX;
    /** The folder, in the server's folder, that the pack goes into. */
    public static final String FOLDER = "bluemap-bta/" + BtaResourcePacks.FOLDER + "/";
    public static final String RELOAD_COMMAND = "/bluemap reload";

    private BtaPackSetup() {}

    /** The warning for the console, with the setup steps. */
    public static String consoleWarning() {
        return """
                No BTA resource pack found: blocks show as placeholder colours until the server has its block pack.
                The pack comes from your own BTA client, so the map looks exactly like your game, content mods included. To add it:
                  1. In BTA: install the BlueMap for BTA Exporter mod and the server's content mods, start the game,
                     and wait on the title screen until the export is done.
                  2. Copy the new %s from the game's %s folder into this server's
                     %s folder.
                  3. On the server: run %s. The map then redraws itself with the real blocks."""
                .formatted(PACK_FILE, folderName(), folderName(), RELOAD_COMMAND);
    }

    private static String folderName() {
        return FOLDER.substring(0, FOLDER.length() - 1);
    }

}
