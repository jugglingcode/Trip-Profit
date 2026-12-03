package com.tripprofit.model;

import com.tripprofit.Formats;
import com.tripprofit.export.TopItems;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * A finished session as kept in history: who, when, and the full {@link ProfitResult} so the
 * detailed breakdown can be re-opened later exactly as it was shown at the time.
 *
 * <p>Start/end time, duration, net GE/HA and GE/HA used all live in {@link #result}; the
 * convenience getters below just expose them. Prices are frozen at the moment the session
 * ended, so old sessions don't change value when the market moves.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SessionRecord
{
	private String id;
	private String account;
	private ProfitResult result;
	/** Biggest costs, e.g. "Shark 7.2K", for the history list. */
	private List<String> topCosts = new ArrayList<>();

	public static SessionRecord create(String account, ProfitResult result)
	{
		final List<String> top = new ArrayList<>();
		for (TopItems.Line line : TopItems.topUsed(result, 5))
		{
			top.add(line.getName() + " " + Formats.gp(line.getGeValue()));
		}
		return new SessionRecord(UUID.randomUUID().toString(), account, result, top);
	}

	public long getStartTime()
	{
		return result.getStartTime();
	}

	public long getEndTime()
	{
		return result.getEndTime();
	}

	public long getDurationMillis()
	{
		return result.getDurationMillis();
	}

	public long getNetGe()
	{
		return result.getNetGe();
	}

	public long getNetHa()
	{
		return result.getNetHa();
	}

	public long getGeUsed()
	{
		return result.getGeUsed();
	}

	public long getHaUsed()
	{
		return result.getHaUsed();
	}
}
