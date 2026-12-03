package com.tripprofit.model;

import lombok.Value;

/**
 * Charges consumed on one item during the session.
 * {@code used} is negative if the item was recharged during the trip; the materials put in
 * then show up as used items and this row offsets them, so the net stays correct.
 */
@Value
public class ChargeUsage
{
	int itemId;
	String name;
	int startCharges;
	int endCharges;
	int used;
	long geValue;
	long haValue;
	/** False when no per-charge cost is known; the row reports charges only. */
	boolean valued;
	/** Shown under the row, e.g. "not re-checked since Start". Null when fine. */
	String note;
}
