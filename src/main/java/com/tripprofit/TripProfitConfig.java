package com.tripprofit;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup(TripProfitConfig.GROUP)
public interface TripProfitConfig extends Config
{
	String GROUP = "tripprofit";

	/** RS-profile keys (per account), not shown in the config panel. */
	String KEY_ACTIVE_SESSION = "activeSession";
	String KEY_CHARGE_STATE = "chargeState";

	enum PriceSource
	{
		RUNELITE("RuneLite setting"),
		GE_GUIDE("GE guide price"),
		WIKI("Wiki real-time");

		private final String label;

		PriceSource(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	@ConfigSection(
		name = "Tracking",
		description = "What is included in each snapshot",
		position = 0
	)
	String trackingSection = "tracking";

	@ConfigSection(
		name = "Display",
		description = "How results are shown",
		position = 1
	)
	String displaySection = "display";

	@ConfigItem(
		keyName = "priceSource",
		name = "Price source",
		description = "Which GE price to use. 'RuneLite setting' follows the global 'Use wiki item prices' option.",
		position = 0,
		section = trackingSection
	)
	default PriceSource priceSource()
	{
		return PriceSource.RUNELITE;
	}

	@ConfigItem(
		keyName = "trackCharges",
		name = "Track item charges",
		description = "Track charges on weapons and jewellery (tridents, sang, shadow, blowpipes, Item Charges plugin items).<br>"
			+ "Use 'Check' on charged weapons before Start and before End for exact numbers.",
		position = 1,
		section = trackingSection
	)
	default boolean trackCharges()
	{
		return true;
	}

	@ConfigItem(
		keyName = "includeLootingBag",
		name = "Include looting bag",
		description = "Count the looting bag contents. The bag must have been opened or checked at least once this login.",
		position = 2,
		section = trackingSection
	)
	default boolean includeLootingBag()
	{
		return true;
	}

	@ConfigItem(
		keyName = "ignoredItems",
		name = "Ignored items",
		description = "Comma-separated item names to leave out of results. Supports * wildcards, e.g. Vial, *teleport tablet",
		position = 3,
		section = trackingSection
	)
	default String ignoredItems()
	{
		return "Vial";
	}

	@ConfigItem(
		keyName = "groupDoses",
		name = "Group doses & charges",
		description = "Combine items like 'Prayer potion(4)' / '(3)' or 'Ring of dueling(8)' / '(7)' into one row counted in doses or charges",
		position = 0,
		section = displaySection
	)
	default boolean groupDoses()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showHighAlch",
		name = "Show High Alch values",
		description = "Show HA values next to GE values on each row",
		position = 1,
		section = displaySection
	)
	default boolean showHighAlch()
	{
		return true;
	}

	@Range(min = 0, max = 50)
	@ConfigItem(
		keyName = "historySize",
		name = "History size",
		description = "How many finished sessions to keep in the History tab (shared by all accounts). 0 turns history off.",
		position = 3,
		section = displaySection
	)
	default int historySize()
	{
		return 30;
	}

	@ConfigItem(
		keyName = "confirmRestart",
		name = "Confirm restart",
		description = "Ask before discarding a running session when Start is pressed again",
		position = 2,
		section = displaySection
	)
	default boolean confirmRestart()
	{
		return true;
	}
}
