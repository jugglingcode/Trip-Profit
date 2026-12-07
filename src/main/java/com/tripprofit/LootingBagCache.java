package com.tripprofit;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.client.config.ConfigManager;

/**
 * Remembers what was in the looting bag the last time the game told us.
 *
 * <p>The looting bag is a real item container ({@code InventoryID.LOOTING_BAG}), but the server
 * only sends its contents when the bag is opened, checked, or its contents change, and the
 * client can drop the container again (e.g. after a world hop or relog). Reading the container
 * directly therefore sees the contents only some of the time.</p>
 *
 * <p>Instead, every {@code ItemContainerChanged} for the bag updates this cache, and snapshots
 * read from the cache. The cache is saved per account (RS profile), so it also survives client
 * restarts. Plugins can't open the bag themselves, so the numbers are only as fresh as the
 * last time you opened, checked or used it.</p>
 *
 * <p>Client thread only.</p>
 */
@Slf4j
@Singleton
class LootingBagCache
{
	private static final String KEY = "lootingBag";

	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	static class Contents
	{
		/** Raw item id → quantity, as the bag reported it. */
		private Map<Integer, Long> items = new LinkedHashMap<>();
		/** When the game last sent the bag's contents (epoch ms); 0 = never seen. */
		private long updatedAt;
	}

	private final ConfigManager configManager;
	private final Gson gson;

	private Contents contents = new Contents();

	@Inject
	LootingBagCache(ConfigManager configManager, Gson gson)
	{
		this.configManager = configManager;
		this.gson = gson;
	}

	/** Load the cached contents for the current account. Call after login / profile change. */
	void load()
	{
		contents = new Contents();
		final String json = configManager.getRSProfileConfiguration(TripProfitConfig.GROUP, KEY);
		if (json == null || json.isEmpty())
		{
			return;
		}
		try
		{
			final Contents loaded = gson.fromJson(json, Contents.class);
			if (loaded != null && loaded.getItems() != null)
			{
				contents = loaded;
			}
		}
		catch (JsonParseException e)
		{
			log.warn("Discarding unreadable looting bag cache", e);
		}
	}

	/** Called for every ItemContainerChanged on the looting bag, including it being emptied. */
	void update(ItemContainer bag)
	{
		final Map<Integer, Long> items = new LinkedHashMap<>();
		for (Item item : bag.getItems())
		{
			if (item.getId() > 0 && item.getQuantity() > 0)
			{
				items.merge(item.getId(), (long) item.getQuantity(), Long::sum);
			}
		}
		contents = new Contents(items, System.currentTimeMillis());
		configManager.setRSProfileConfiguration(TripProfitConfig.GROUP, KEY, gson.toJson(contents));
		log.debug("Looting bag cache updated: {} item types", items.size());
	}

	/** True once the bag's contents have been seen at least once on this account. */
	boolean isKnown()
	{
		return contents.getUpdatedAt() > 0;
	}

	long getUpdatedAt()
	{
		return contents.getUpdatedAt();
	}

	/** Raw item id → quantity from the last time the bag was seen. */
	Map<Integer, Long> getItems()
	{
		return Collections.unmodifiableMap(contents.getItems());
	}
}
