package de.bluecolored.bluemap.common.plugin;

import com.flowpowered.math.vector.Vector2i;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BlueMap for BTA: only live updates near an online player are priority tasks. */
public class LiveUpdatePriorityTest {

    @Test
    public void regionsAroundPlayersArePriority() {
        List<Vector2i> players = List.of(new Vector2i(0, -1), new Vector2i(10, 10));
        assertTrue(MapUpdateService.isNearPlayer(players, new Vector2i(0, -1)));
        assertTrue(MapUpdateService.isNearPlayer(players, new Vector2i(1, 0)));
        assertTrue(MapUpdateService.isNearPlayer(players, new Vector2i(-1, -2)));
        assertTrue(MapUpdateService.isNearPlayer(players, new Vector2i(9, 11)));
        assertFalse(MapUpdateService.isNearPlayer(players, new Vector2i(2, -1)));
        assertFalse(MapUpdateService.isNearPlayer(players, new Vector2i(0, 1)));
        assertFalse(MapUpdateService.isNearPlayer(List.of(), new Vector2i(0, 0)));
    }

}
