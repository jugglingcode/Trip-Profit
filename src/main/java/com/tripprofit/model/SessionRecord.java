package com.tripprofit.model;

import com.tripprofit.Formats;
import com.tripprofit.export.TopItems;
import java.util.ArrayList;
import java.util.Collections;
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
	/** Optional user-given name, e.g. "Vorkath w/ new bow". Null or empty = unnamed. */
	private String name;
	/** What was killed during the trip, one row per kind of monster. Empty for older sessions. */
	private List<KillEntry> kills = new ArrayList<>();

	/** Longest name we keep; long enough for a note, short enough for the side panel. */
	public static final int MAX_NAME_LENGTH = 60;

	public SessionRecord(String id, String account, ProfitResult result, List<String> topCosts)
	{
		this(id, account, result, topCosts, null, new ArrayList<>());
	}

	public SessionRecord(String id, String account, ProfitResult result, List<String> topCosts, String name)
	{
		this(id, account, result, topCosts, name, new ArrayList<>());
	}

	/** Never null, even for sessions saved before kill tracking existed. */
	public List<KillEntry> getKills()
	{
		return kills == null ? Collections.emptyList() : kills;
	}

	public static SessionRecord create(String account, ProfitResult result)
	{
		final List<String> top = new ArrayList<>();
		for (TopItems.Line line : TopItems.topUsed(result, 5))
		{
			top.add(line.getName() + " " + Formats.gp(line.getGeValue()));
		}
		return new SessionRecord(UUID.randomUUID().toString(), account, result, top);
	}

	public boolean hasName()
	{
		return name != null && !name.isEmpty();
	}

	/**
	 * Tidy a name typed by the user: single line, trimmed, capped at {@link #MAX_NAME_LENGTH}.
	 *
	 * @return the cleaned name, or null if nothing is left (which clears the name)
	 */
	public static String cleanName(String raw)
	{
		if (raw == null)
		{
			return null;
		}
		String s = raw.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").trim();
		if (s.length() > MAX_NAME_LENGTH)
		{
			s = s.substring(0, MAX_NAME_LENGTH).trim();
		}
		return s.isEmpty() ? null : s;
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
