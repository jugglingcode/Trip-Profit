package com.tripprofit.kills;

import com.tripprofit.model.KillEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Groups kills by type and name, so a trip shows one row per kind of monster
 * ("Goblin x12", "Guard x3") however many different things were killed.
 * No RuneLite dependencies, so it can be unit-tested.
 */
public class KillTally
{
	private final Map<String, KillEntry> entries = new LinkedHashMap<>();

	public KillTally()
	{
	}

	/** Rebuild from a saved list (e.g. after a client restart mid-trip). */
	public KillTally(List<KillEntry> saved)
	{
		if (saved != null)
		{
			for (KillEntry e : saved)
			{
				if (e != null && e.getName() != null && e.getType() != null)
				{
					entries.put(key(e.getType(), e.getName()), copy(e));
				}
			}
		}
	}

	public void add(KillEntry.Type type, String name, int npcId, int combatLevel, int count,
		int iconItemId, long lootGe, long lootHa)
	{
		final KillEntry e = entries.computeIfAbsent(key(type, name),
			k -> new KillEntry(type, name, npcId, iconItemId, combatLevel, 0, 0, 0));
		e.setCount(e.getCount() + count);
		e.setLootGe(e.getLootGe() + lootGe);
		e.setLootHa(e.getLootHa() + lootHa);
		if (e.getNpcId() < 0 && npcId >= 0)
		{
			e.setNpcId(npcId);
		}
		if (e.getIconItemId() < 0 && iconItemId >= 0)
		{
			e.setIconItemId(iconItemId);
		}
		if (e.getCombatLevel() != combatLevel)
		{
			e.setCombatLevel(0); // same name, different levels: don't show a misleading level
		}
	}

	/** Snapshot of the rows, most kills first. */
	public List<KillEntry> list()
	{
		final List<KillEntry> out = new ArrayList<>();
		for (KillEntry e : entries.values())
		{
			out.add(copy(e));
		}
		out.sort(Comparator.comparingInt(KillEntry::getCount).reversed()
			.thenComparing(Comparator.comparingLong(KillEntry::getLootGe).reversed())
			.thenComparing(KillEntry::getName));
		return out;
	}

	/** NPC kills only (events and pickpockets aren't kills). */
	public static int totalKills(List<KillEntry> kills)
	{
		int n = 0;
		if (kills != null)
		{
			for (KillEntry e : kills)
			{
				if (e.getType() == KillEntry.Type.NPC)
				{
					n += e.getCount();
				}
			}
		}
		return n;
	}

	private static String key(KillEntry.Type type, String name)
	{
		return type + ":" + name.toLowerCase(Locale.ROOT);
	}

	private static KillEntry copy(KillEntry e)
	{
		return new KillEntry(e.getType(), e.getName(), e.getNpcId(), e.getIconItemId(), e.getCombatLevel(),
			e.getCount(), e.getLootGe(), e.getLootHa());
	}
}
