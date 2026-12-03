package com.tripprofit.model;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Everything the player is carrying at one moment: inventory, equipment, rune pouch,
 * quiver, looting bag and blowpipe contents are merged into one item-id → quantity map.
 *
 * <p>Merging is deliberate: equipping an item from the inventory, or moving runes from the
 * inventory into the pouch, must not show up as "used". Only items that actually left the
 * player count.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Snapshot
{
	private long timestamp;
	/** Canonical (un-noted) item id → total quantity carried. */
	private Map<Integer, Long> items = new LinkedHashMap<>();
	/** Charge readings keyed by {@link ChargeReading#getKey()}. */
	private Map<String, ChargeReading> charges = new LinkedHashMap<>();

	public long quantity(int itemId)
	{
		return items.getOrDefault(itemId, 0L);
	}
}
