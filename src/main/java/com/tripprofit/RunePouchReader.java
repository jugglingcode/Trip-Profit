package com.tripprofit;

import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.EnumComposition;
import net.runelite.api.EnumID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarbitID;

/**
 * Reads the runes stored in a Rune pouch / Divine rune pouch.
 *
 * <p>The pouch is not an item container. The server sends its contents as varbits, the same
 * ones RuneLite's own Rune Pouch plugin (RunepouchOverlay) reads:</p>
 * <ul>
 *   <li>{@code RUNE_POUCH_TYPE_1..6}: a small rune <i>index</i> per slot (0 = empty).
 *       It is not an item id.</li>
 *   <li>{@code RUNE_POUCH_QUANTITY_1..6}: how many of that rune.</li>
 * </ul>
 * <p>The index is turned into a real item id with the cache enum
 * {@link EnumID#RUNEPOUCH_RUNE} (enum 982). Six slots cover the divine pouch; a regular
 * pouch leaves the extra slots at 0.</p>
 *
 * <p>The varbits describe "the" pouch regardless of where it is, so callers must only read
 * them when a pouch is actually in the inventory.</p>
 */
@Singleton
class RunePouchReader
{
	private static final int[] TYPE_VARBITS = {
		VarbitID.RUNE_POUCH_TYPE_1, VarbitID.RUNE_POUCH_TYPE_2, VarbitID.RUNE_POUCH_TYPE_3,
		VarbitID.RUNE_POUCH_TYPE_4, VarbitID.RUNE_POUCH_TYPE_5, VarbitID.RUNE_POUCH_TYPE_6
	};
	private static final int[] QUANTITY_VARBITS = {
		VarbitID.RUNE_POUCH_QUANTITY_1, VarbitID.RUNE_POUCH_QUANTITY_2, VarbitID.RUNE_POUCH_QUANTITY_3,
		VarbitID.RUNE_POUCH_QUANTITY_4, VarbitID.RUNE_POUCH_QUANTITY_5, VarbitID.RUNE_POUCH_QUANTITY_6
	};

	private final Client client;

	@Inject
	RunePouchReader(Client client)
	{
		this.client = client;
	}

	static boolean isRunePouch(int itemId)
	{
		return itemId == ItemID.BH_RUNE_POUCH || itemId == ItemID.BH_RUNE_POUCH_TROUVER
			|| itemId == ItemID.DIVINE_RUNE_POUCH || itemId == ItemID.DIVINE_RUNE_POUCH_TROUVER;
	}

	/**
	 * Add the pouch's runes to {@code items}. Client thread only.
	 *
	 * @return number of rune stacks found
	 */
	int addContents(Map<Integer, Long> items)
	{
		final EnumComposition runeEnum = client.getEnum(EnumID.RUNEPOUCH_RUNE);
		int stacks = 0;
		for (int i = 0; i < TYPE_VARBITS.length; i++)
		{
			final int runeIndex = client.getVarbitValue(TYPE_VARBITS[i]);
			final int amount = client.getVarbitValue(QUANTITY_VARBITS[i]);
			if (runeIndex == 0 || amount <= 0)
			{
				continue;
			}
			final int itemId = runeEnum.getIntValue(runeIndex);
			if (itemId <= 0)
			{
				continue;
			}
			items.merge(itemId, (long) amount, Long::sum);
			stacks++;
		}
		return stacks;
	}
}
