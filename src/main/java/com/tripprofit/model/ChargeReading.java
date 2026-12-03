package com.tripprofit.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * The charge count of one charged item at the moment a snapshot was taken.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChargeReading
{
	public enum Source
	{
		/** Value kept up to date by RuneLite's built-in Item Charges plugin. */
		ITEM_CHARGES_PLUGIN,
		/** Value parsed by this plugin from the item's "Check" chat message. */
		CHECK_MESSAGE
	}

	/** Stable key, e.g. "trident of the swamp" or "itemcharge:dodgyNecklace". */
	private String key;
	private String displayName;
	private int itemId;
	/** Remaining charges, or -1 when unknown. */
	private int charges;
	private Source source;
	/** When the charge value was last learned (epoch ms), 0 if never. */
	private long updatedAt;
	/**
	 * True when the consumption is already counted as real items in the snapshot
	 * (blowpipe darts and scales), so the charge row is informational only.
	 */
	private boolean valuedAsItems;

	public boolean isKnown()
	{
		return charges >= 0;
	}
}
