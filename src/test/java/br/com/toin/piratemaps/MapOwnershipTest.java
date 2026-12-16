package br.com.toin.piratemaps;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MapOwnershipTest {
    private final UUID creator = UUID.randomUUID();
    private final UUID finder = UUID.randomUUID();
    private final UUID firstMate = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    void returnedChartDiscardsTemporaryEditsToTheEditorList() {
        var ownership = new MapOwnership(creator);
        assertTrue(ownership.changeEditor(creator, firstMate, true));
        ownership.pickUp(finder);
        assertTrue(ownership.canEdit(firstMate));
        assertTrue(ownership.canEdit(finder));
        assertFalse(ownership.changeEditor(firstMate, other, true));
        assertFalse(ownership.changeEditor(creator, other, true));
        assertTrue(ownership.changeEditor(finder, firstMate, false));
        assertTrue(ownership.changeEditor(finder, other, true));
        ownership.pickUp(creator);
        assertEquals(creator, ownership.controller());
        assertTrue(ownership.canEdit(firstMate));
        assertFalse(ownership.canEdit(other));
    }

    @Test
    void fiveMinutesMustBeContinuousAndConsolidationKeepsTheNewEditorList() {
        var ownership = new MapOwnership(creator);
        ownership.pickUp(finder);
        ownership.custodyTicks = MapOwnership.CLAIM_TICKS - 1;
        ownership.leaveInventory(finder);
        ownership.pickUp(finder);
        assertTrue(ownership.changeEditor(finder, firstMate, true));
        ownership.tickPossession(finder);
        assertEquals(1, ownership.custodyTicks);
        assertEquals(creator, ownership.owner);
        ownership.custodyTicks = MapOwnership.CLAIM_TICKS - 1;
        ownership.tickPossession(finder);
        assertEquals(creator, ownership.owner);
        ownership.tickPossession(finder);
        assertEquals(finder, ownership.owner);
        assertNull(ownership.claimant);
        assertTrue(ownership.canEdit(firstMate));
    }
}
