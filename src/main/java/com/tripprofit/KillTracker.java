package com.tripprofit;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.tripprofit.kills.KillTally;
import com.tripprofit.model.KillEntry;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.NPCComposition;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.util.Text;

/**
 * Counts what was killed during the running trip, one row per kind of monster.
 *
 * <p><b>NPC kills</b> come from {@code ServerNpcLoot}: RuneLite relays the game's own in-game
 * loot tracker, so the <i>server</i> decides whose kill it was. Hitting a monster that someone
 * else kills doesn't count. RuneLite's Loot Tracker plugin uses the same event. A kill that
 * drops nothing at all produces no event and isn't counted (rare: most monsters always drop
 * bones or ashes).</p>
 *
 * <p>The server also reports pickpocket loot as NPC loot. Like the Loot Tracker, we spot the
 * "You pick ...'s pocket" message on the same game tick and ignore that NPC loot.</p>
 *
 * <p><b>Events and pickpockets</b> (Barrows, raids, the Gauntlet, clue caskets, thieving) come
 * from {@link LootReceived}, which the Loot Tracker plugin posts; only those types are taken
 * from it, so NPC kills are never counted twice. If the Loot Tracker plugin is off, NPC kills
 * still work and only these extras are missing.</p>
 *
 * <p>The running tally is saved per account so it survives a client restart mid-trip.
 * Client thread only.</p>
 */
@Slf4j
@Singleton
public class KillTracker
{
	static final String KEY_ACTIVE_KILLS = "activeKills";

	/** Same pattern RuneLite's Loot Tracker uses to recognise pickpocketing. */
	private static final Pattern PICKPOCKET = Pattern.compile("You pick (the )?(?<target>.+)'s? pocket.*");

	private static final Type LIST_TYPE = new TypeToken<List<KillEntry>>()
	{
	}.getType();

	private final Client client;
	private final ItemManager itemManager;
	private final ConfigManager configManager;
	private final TripProfitConfig config;
	private final Gson gson;

	/** Null while no trip is running. */
	private KillTally tally;
	private int pickpocketTick = -1;

	@Inject
	KillTracker(Client client, ItemManager itemManager, ConfigManager configManager, TripProfitConfig config, Gson gson)
	{
		this.client = client;
		this.itemManager = itemManager;
		this.configManager = configManager;
		this.config = config;
		this.gson = gson;
	}

	/** A trip started: begin counting from zero. */
	void start()
	{
		tally = new KillTally();
		save();
	}

	/** The trip ended or was discarded. */
	void stop()
	{
		tally = null;
		configManager.unsetRSProfileConfiguration(TripProfitConfig.GROUP, KEY_ACTIVE_KILLS);
	}

	/** After login: restore the tally of a trip that's still running, if any. */
	void load(boolean sessionActive)
	{
		tally = null;
		if (!sessionActive)
		{
			return;
		}
		List<KillEntry> saved = null;
		final String json = configManager.getRSProfileConfiguration(TripProfitConfig.GROUP, KEY_ACTIVE_KILLS);
		if (json != null && !json.isEmpty())
		{
			try
			{
				saved = gson.fromJson(json, LIST_TYPE);
			}
			catch (JsonParseException e)
			{
				log.warn("Discarding unreadable kill tally", e);
			}
		}
		tally = new KillTally(saved);
	}

	/** Kills so far this trip, most first. Empty when no trip is running. */
	List<KillEntry> getKills()
	{
		return tally == null ? Collections.emptyList() : tally.list();
	}

	void onGameMessage(String message)
	{
		if (PICKPOCKET.matcher(Text.removeTags(message)).matches())
		{
			pickpocketTick = client.getTickCount();
		}
	}

	void onServerNpcLoot(NPCComposition composition, Collection<ItemStack> items)
	{
		if (tally == null || !config.trackKills())
		{
			return;
		}
		if (pickpocketTick == client.getTickCount())
		{
			return; // pickpocket loot, not a kill
		}

		NPCComposition npc = composition;
		if (npc.getConfigs() != null)
		{
			// Some NPCs change form (varbit-based); use the form that was actually there
			final NPCComposition transformed = npc.transform();
			if (transformed != null)
			{
				npc = transformed;
			}
		}
		final String name = Text.removeTags(npc.getName());
		if (name.isEmpty() || "null".equals(name))
		{
			return;
		}

		final long[] value = value(items);
		tally.add(KillEntry.Type.NPC, name, npc.getId(), npc.getCombatLevel(), 1, -1, value[0], value[1]);
		save();
		log.debug("Kill: {} (loot {} gp)", name, value[0]);
	}

	void onLootReceived(LootReceived event)
	{
		if (tally == null || !config.trackKills())
		{
			return;
		}
		final KillEntry.Type type;
		switch (event.getType())
		{
			case EVENT:
				type = KillEntry.Type.EVENT;
				break;
			case PICKPOCKET:
				type = KillEntry.Type.PICKPOCKET;
				break;
			default:
				return; // NPC kills come from ServerNpcLoot; PvP isn't tracked
		}

		final long[] value = value(event.getItems());
		tally.add(type, event.getName(), -1, event.getCombatLevel(), Math.max(1, event.getAmount()),
			(int) value[2], value[0], value[1]);
		save();
	}

	/** @return {GE value, HA value, id of the most valuable item (icon for events)} */
	private long[] value(Collection<ItemStack> items)
	{
		final PriceLookup prices = new ItemManagerPriceLookup(itemManager, config.priceSource());
		long ge = 0;
		long ha = 0;
		long best = -1;
		int bestId = -1;
		for (ItemStack stack : items)
		{
			final int id = itemManager.canonicalize(stack.getId()); // noted drops → base item
			final long stackGe = prices.gePrice(id) * stack.getQuantity();
			ge += stackGe;
			ha += prices.haPrice(id) * stack.getQuantity();
			if (stackGe > best)
			{
				best = stackGe;
				bestId = id;
			}
		}
		return new long[]{ge, ha, bestId};
	}

	private void save()
	{
		configManager.setRSProfileConfiguration(TripProfitConfig.GROUP, KEY_ACTIVE_KILLS, gson.toJson(tally.list()));
	}
}
