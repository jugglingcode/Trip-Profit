package com.tripprofit.model;

import lombok.Value;

/**
 * One row in the results: an item (or a dose/charge group of items) that was used or gained.
 * Values are always expressed from the row's own point of view, so a "used" row with
 * a positive geValue cost that much.
 */
@Value
public class ItemDelta
{
	/** Item id used for the icon. */
	int itemId;
	String name;
	/** Absolute quantity changed (items, or doses/charges for grouped rows). */
	long quantity;
	/** "doses", "charges", or null for plain item counts. */
	String unit;
	long geValue;
	long haValue;
}
