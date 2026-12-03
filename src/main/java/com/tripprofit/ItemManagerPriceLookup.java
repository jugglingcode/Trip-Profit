package com.tripprofit;

import java.util.HashMap;
import java.util.Map;
import net.runelite.api.ItemComposition;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.game.ItemManager;

/**
 * {@link PriceLookup} backed by RuneLite's {@link ItemManager}.
 * Must be used on the client thread ({@link ItemManager#getItemComposition} asserts it).
 * Results are cached for the lifetime of one calculation so every row of a result uses the
 * same price, even if the price feed refreshes mid-calculation.
 */
class ItemManagerPriceLookup implements PriceLookup
{
	private final ItemManager itemManager;
	private final TripProfitConfig.PriceSource source;
	private final Map<Integer, Long> geCache = new HashMap<>();

	ItemManagerPriceLookup(ItemManager itemManager, TripProfitConfig.PriceSource source)
	{
		this.itemManager = itemManager;
		this.source = source;
	}

	@Override
	public long gePrice(int itemId)
	{
		return geCache.computeIfAbsent(itemId, id ->
		{
			// getItemPrice handles coins (1), platinum tokens (1000), noted ids,
			// worn variants and multi-item mappings (e.g. charged weapons → components)
			switch (source)
			{
				case GE_GUIDE:
					return itemManager.getItemPriceWithSource(id, false);
				case WIKI:
					return itemManager.getItemPriceWithSource(id, true);
				case RUNELITE:
				default:
					return itemManager.getItemPrice(id);
			}
		});
	}

	@Override
	public long haPrice(int itemId)
	{
		// Currency has no alch value in its composition; treat it at face value
		if (itemId == ItemID.COINS)
		{
			return 1;
		}
		if (itemId == ItemID.PLATINUM)
		{
			return 1000;
		}
		return composition(itemId).getHaPrice();
	}

	@Override
	public String name(int itemId)
	{
		return composition(itemId).getName();
	}

	@Override
	public boolean isDrinkable(int itemId)
	{
		final String[] actions = composition(itemId).getInventoryActions();
		if (actions == null)
		{
			return false;
		}
		for (String a : actions)
		{
			if ("Drink".equalsIgnoreCase(a))
			{
				return true;
			}
		}
		return false;
	}

	private ItemComposition composition(int itemId)
	{
		return itemManager.getItemComposition(itemId);
	}
}
