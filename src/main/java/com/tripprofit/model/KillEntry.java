package com.tripprofit.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Everything killed (or looted) of one kind during a trip: "Vorkath x37", "Barrows x4".
 * The loot values are what dropped, for information; profit itself always comes from the
 * Start/End snapshots.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class KillEntry
{
	public enum Type
	{
		/** An NPC kill, as recorded by the game's own loot tracker. */
		NPC,
		/** Chest/reward content: Barrows, raids, the Gauntlet, clue caskets... */
		EVENT,
		PICKPOCKET
	}

	private Type type;
	private String name;
	/** NPC id for the model icon, or -1 for events. */
	private int npcId;
	/** Item id for the icon of events (their most valuable drop), or -1. */
	private int iconItemId;
	/** Combat level, or 0 if unknown / mixed levels. */
	private int combatLevel;
	private int count;
	private long lootGe;
	private long lootHa;
}
