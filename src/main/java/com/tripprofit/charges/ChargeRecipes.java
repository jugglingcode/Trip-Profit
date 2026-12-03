package com.tripprofit.charges;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.Value;
import net.runelite.api.gameval.ItemID;

/**
 * What one charge of an item costs, expressed as the materials that go into it.
 * Pricing the materials at live GE/HA prices means the charge cost tracks the market
 * instead of going stale.
 *
 * <p>Recipes come from the OSRS Wiki (checked December 2026). Jagex occasionally rebalances
 * these (the Sanguinesti staff dropped from 3 to 2 blood runes per charge), so if a number
 * looks wrong, this table is the one place to fix it.</p>
 */
public final class ChargeRecipes
{
	@Value
	public static class Component
	{
		int itemId;
		double perCharge;
	}

	@Value
	public static class Recipe
	{
		List<Component> components;
		/**
		 * Fraction of the charged item's own price that one charge represents, for items
		 * that are consumed rather than recharged (e.g. a dodgy necklace has 10 charges,
		 * so one charge = 1/10 of a necklace).
		 */
		double selfFractionPerCharge;
	}

	/** Lower-case name fragment → recipe. Checked in insertion order with {@code contains}. */
	private static final Map<String, Recipe> RECIPES = new LinkedHashMap<>();

	static
	{
		// Powered staves
		materials("trident of the seas",
			c(ItemID.FIRERUNE, 5), c(ItemID.CHAOSRUNE, 1), c(ItemID.DEATHRUNE, 1), c(ItemID.COINS, 10));
		materials("trident of the swamp",
			c(ItemID.FIRERUNE, 5), c(ItemID.CHAOSRUNE, 1), c(ItemID.DEATHRUNE, 1), c(ItemID.SNAKEBOSS_SCALE, 1));
		materials("sanguinesti staff", c(ItemID.BLOODRUNE, 2));
		materials("tumeken's shadow", c(ItemID.SOULRUNE, 2), c(ItemID.CHAOSRUNE, 5));
		materials("warped sceptre", c(ItemID.CHAOSRUNE, 2), c(ItemID.EARTHRUNE, 5));
		materials("toxic staff of the dead", c(ItemID.SNAKEBOSS_SCALE, 1));
		// Scythe: 100 charges = 300 blood runes + 1 vial of blood
		materials("scythe of vitur", c(ItemID.BLOODRUNE, 3), c(ItemID.VIAL_BLOOD, 0.01));

		// Items tracked by RuneLite's Item Charges plugin: one charge = 1/max of the item
		self("dodgy necklace", 10);
		self("binding necklace", 16);
		self("ring of forging", 140);
		self("amulet of chemistry", 5);
		self("amulet of bounty", 10);
		self("bracelet of slaughter", 30);
		self("expeditious bracelet", 30);
		self("bracelet of clay", 28);
		// The active essence is untradeable; price it as 1/1000 of an inactive one
		RECIPES.put("blood essence", new Recipe(
			Collections.singletonList(c(ItemID.BLOOD_ESSENCE_INACTIVE, 1d / 1000)), 0));
	}

	private ChargeRecipes()
	{
	}

	/** @return the recipe for an item name, or null if one charge has no known price. */
	public static Recipe forName(String itemName)
	{
		if (itemName == null)
		{
			return null;
		}
		final String lower = itemName.toLowerCase(Locale.ROOT);
		for (Map.Entry<String, Recipe> e : RECIPES.entrySet())
		{
			if (lower.contains(e.getKey()))
			{
				return e.getValue();
			}
		}
		return null;
	}

	private static Component c(int itemId, double perCharge)
	{
		return new Component(itemId, perCharge);
	}

	private static void materials(String name, Component... components)
	{
		RECIPES.put(name, new Recipe(Arrays.asList(components), 0));
	}

	private static void self(String name, int maxCharges)
	{
		RECIPES.put(name, new Recipe(Collections.emptyList(), 1d / maxCharges));
	}
}
