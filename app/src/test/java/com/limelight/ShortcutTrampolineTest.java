package com.limelight;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShortcutTrampolineTest {
    @Test
    public void distinguishesMatchingSessionsFromConflictsWithMissingUuids() {
        assertTrue(ShortcutTrampoline.canStartWithoutQuitting(0, null, 12, null));
        assertTrue(ShortcutTrampoline.canStartWithoutQuitting(12, null, 12, null));
        assertTrue(ShortcutTrampoline.canStartWithoutQuitting(12, "same", 34, "same"));
        assertFalse(ShortcutTrampoline.canStartWithoutQuitting(12, null, 34, null));
        assertFalse(ShortcutTrampoline.canStartWithoutQuitting(12, "", 34, ""));
        assertFalse(ShortcutTrampoline.canStartWithoutQuitting(12, "running", 34, "requested"));
    }
}
