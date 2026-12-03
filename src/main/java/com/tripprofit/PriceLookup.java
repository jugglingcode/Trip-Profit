package com.tripprofit;

/**
 * Item data the profit calculation needs. Kept as an interface so {@link ProfitCalculator}
 * has no RuneLite dependencies and can be unit-tested with fake prices.
 */
public interface PriceLookup
{
	/** Grand Exchange price of one item (0 if untradeable/unknown). */
	long gePrice(int itemId);

	/** High Alchemy value of one item. */
	long haPrice(int itemId);

	String name(int itemId);

	/** True for potions and other drinkables, used to label dose groups. */
	boolean isDrinkable(int itemId);
}
