package com.tripprofit.kills;

import static org.junit.Assert.assertEquals;
import com.tripprofit.model.KillEntry;
import java.util.List;
import org.junit.Test;

public class KillTallyTest
{
	@Test
	public void groupsEachMonsterIntoOneRow()
	{
		final KillTally t = new KillTally();
		t.add(KillEntry.Type.NPC, "Goblin", 3029, 2, 1, -1, 50, 20);
		t.add(KillEntry.Type.NPC, "Guard", 3010, 21, 1, -1, 300, 100);
		t.add(KillEntry.Type.NPC, "Goblin", 3029, 2, 1, -1, 70, 30);
		t.add(KillEntry.Type.NPC, "goblin", 3030, 2, 1, -1, 10, 0); // same monster, other id/case

		final List<KillEntry> rows = t.list();
		assertEquals(2, rows.size());
		final KillEntry goblin = rows.get(0); // most kills first
		assertEquals("Goblin", goblin.getName());
		assertEquals(3, goblin.getCount());
		assertEquals(130, goblin.getLootGe());
		assertEquals(3029, goblin.getNpcId()); // first id kept for the icon
		assertEquals(2, goblin.getCombatLevel());
		assertEquals(4, KillTally.totalKills(rows));
	}

	@Test
	public void mixedLevelsHideTheLevelAndEventsAreNotKills()
	{
		final KillTally t = new KillTally();
		t.add(KillEntry.Type.NPC, "Skeleton", 70, 22, 1, -1, 0, 0);
		t.add(KillEntry.Type.NPC, "Skeleton", 71, 25, 1, -1, 0, 0);
		t.add(KillEntry.Type.EVENT, "Barrows", -1, 0, 1, 4708, 250_000, 0);
		t.add(KillEntry.Type.PICKPOCKET, "Master Farmer", -1, 0, 5, 5295, 9_000, 0);

		final List<KillEntry> rows = t.list();
		assertEquals(0, rows.stream().filter(e -> e.getName().equals("Skeleton")).findFirst().get().getCombatLevel());
		assertEquals(2, KillTally.totalKills(rows)); // only the skeletons count as kills

		// Saved and restored mid-trip (client restart)
		final KillTally restored = new KillTally(rows);
		restored.add(KillEntry.Type.EVENT, "Barrows", -1, 0, 1, -1, 100_000, 0);
		assertEquals(2, restored.list().stream().filter(e -> e.getName().equals("Barrows")).findFirst().get().getCount());
	}
}
