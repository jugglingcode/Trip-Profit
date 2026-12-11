package com.tripprofit.history;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.model.SessionRecord;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.config.ConfigManager;

/**
 * Finished sessions, newest first.
 *
 * <p><b>Storage:</b> one global list (not per RS profile) in the RuneLite config, group
 * {@code tripprofit}, key {@code sessionHistory}. Global so you can compare sessions across
 * all your accounts in one place; every record stores its account name. Being normal config,
 * it survives restarts and follows your RuneLite profile if you sync it.</p>
 *
 * <p>The list is capped by the "History size" setting (default 30, max 50). Each record keeps
 * its full item breakdown so it can be re-opened; a typical session is a few KB of JSON.</p>
 *
 * <p>Called from both the client thread (adding) and the EDT (deleting), so it's synchronized.</p>
 */
@Slf4j
@Singleton
public class SessionHistory
{
	public static final String KEY = "sessionHistory";
	private static final Type LIST_TYPE = new TypeToken<List<SessionRecord>>()
	{
	}.getType();

	private final ConfigManager configManager;
	private final TripProfitConfig config;
	private final Gson gson;

	private final List<SessionRecord> records = new ArrayList<>();

	@Inject
	SessionHistory(ConfigManager configManager, TripProfitConfig config, Gson gson)
	{
		this.configManager = configManager;
		this.config = config;
		this.gson = gson;
	}

	public synchronized void load()
	{
		records.clear();
		final String json = configManager.getConfiguration(TripProfitConfig.GROUP, KEY);
		if (json == null || json.isEmpty())
		{
			return;
		}
		try
		{
			final List<SessionRecord> loaded = gson.fromJson(json, LIST_TYPE);
			if (loaded != null)
			{
				for (SessionRecord r : loaded)
				{
					if (r != null && r.getResult() != null)
					{
						records.add(r);
					}
				}
			}
			log.debug("Loaded {} history sessions", records.size());
		}
		catch (JsonParseException e)
		{
			log.warn("Discarding unreadable session history", e);
		}
	}

	/** Snapshot of the list, newest first. Safe to iterate on any thread. */
	public synchronized List<SessionRecord> getRecords()
	{
		return new ArrayList<>(records);
	}

	public synchronized int size()
	{
		return records.size();
	}

	public synchronized void add(SessionRecord record)
	{
		records.add(0, record);
		trim();
		save();
	}

	public synchronized void delete(String id)
	{
		if (records.removeIf(r -> r.getId().equals(id)))
		{
			save();
		}
	}

	/**
	 * Name or rename a session. The record objects in this list are the same ones shown in the
	 * panel, so the new name shows everywhere once the panel re-renders.
	 *
	 * @param name already cleaned with {@link SessionRecord#cleanName}; null clears the name
	 */
	public synchronized void rename(String id, String name)
	{
		for (SessionRecord r : records)
		{
			if (r.getId().equals(id))
			{
				r.setName(name);
				save();
				return;
			}
		}
	}

	public synchronized void clear()
	{
		records.clear();
		save();
	}

	/** Re-apply the size limit, e.g. after the setting is lowered. */
	public synchronized void applyLimit()
	{
		if (trim())
		{
			save();
		}
	}

	private boolean trim()
	{
		final int max = Math.max(0, config.historySize());
		boolean changed = false;
		while (records.size() > max)
		{
			records.remove(records.size() - 1);
			changed = true;
		}
		return changed;
	}

	private void save()
	{
		if (records.isEmpty())
		{
			configManager.unsetConfiguration(TripProfitConfig.GROUP, KEY);
		}
		else
		{
			configManager.setConfiguration(TripProfitConfig.GROUP, KEY, gson.toJson(records));
		}
	}
}
