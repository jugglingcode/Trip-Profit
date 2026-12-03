package com.tripprofit.model;

import java.util.List;
import lombok.Value;

@Value
public class ProfitResult
{
	long startTime;
	long endTime;

	/** Sorted by GE value, highest first. */
	List<ItemDelta> used;
	List<ItemDelta> gained;
	List<ChargeUsage> charges;

	/** Items used plus charge costs. */
	long geUsed;
	long haUsed;
	long geGained;
	long haGained;
	/** Portion of geUsed / haUsed that came from item charges. */
	long geChargeCost;
	long haChargeCost;

	public long getNetGe()
	{
		return geGained - geUsed;
	}

	public long getNetHa()
	{
		return haGained - haUsed;
	}

	public long getDurationMillis()
	{
		return Math.max(0, endTime - startTime);
	}

	/** Net GE profit per hour, or 0 for sessions under a minute (too noisy to be useful). */
	public long getNetGePerHour()
	{
		long ms = getDurationMillis();
		if (ms < 60_000)
		{
			return 0;
		}
		return (long) (getNetGe() * (3_600_000d / ms));
	}

	public boolean isEmpty()
	{
		return used.isEmpty() && gained.isEmpty() && charges.isEmpty();
	}
}
