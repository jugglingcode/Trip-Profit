package com.tripprofit.charges;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.model.ChargeReading;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.ItemManager;
import net.runelite.client.util.Text;
import net.runelite.http.api.item.ItemPrice;

/**
 * Knows how many charges the player's charged items have.
 *
 * <p>There is no varbit for most weapon charges (tridents, sang, shadow, blowpipe), so the
 * only reliable source is the message the game prints when you use "Check" on the item.
 * This class parses those messages and remembers the last value per item, persisted per
 * account so it survives client restarts. For exact usage, Check the weapon before pressing
 * Start and again before pressing End; the results flag any item that was not re-checked.</p>
 *
 * <p>Jewellery like dodgy necklaces, binding necklaces and rings of forging is already tracked
 * live by RuneLite's built-in <b>Item Charges</b> plugin. That plugin stores its counts in the
 * RS-profile config group {@code itemCharge}, so we read them from {@link ConfigManager}
 * instead of duplicating its chat parsing. (It must be enabled for those values to update.)</p>
 *
 * <p>All methods run on the client thread.</p>
 */
@Slf4j
@Singleton
public class ChargeTracker
{
	/** Config group and keys used by net.runelite.client.plugins.itemcharges.ItemChargeConfig. */
	private static final String ITEM_CHARGE_GROUP = "itemCharge";
	private static final Map<String, String> ITEM_CHARGE_KEYS = new LinkedHashMap<>();

	static
	{
		// lower-case item name prefix → ItemChargeConfig key
		ITEM_CHARGE_KEYS.put("dodgy necklace", "dodgyNecklace");
		ITEM_CHARGE_KEYS.put("binding necklace", "bindingNecklace");
		ITEM_CHARGE_KEYS.put("ring of forging", "ringOfForging");
		ITEM_CHARGE_KEYS.put("explorer's ring", "explorerRing");
		ITEM_CHARGE_KEYS.put("amulet of chemistry", "amuletOfChemistry");
		ITEM_CHARGE_KEYS.put("amulet of bounty", "amuletOfBounty");
		ITEM_CHARGE_KEYS.put("chronicle", "chronicle");
		ITEM_CHARGE_KEYS.put("bracelet of slaughter", "braceletOfSlaughter");
		ITEM_CHARGE_KEYS.put("expeditious bracelet", "expeditiousBracelet");
		ITEM_CHARGE_KEYS.put("blood essence (active)", "bloodEssence");
		ITEM_CHARGE_KEYS.put("bracelet of clay", "braceletOfClay");
	}

	/**
	 * "Your Trident of the seas has 2,345 charges." / "... has one charge." / "... has no charges."
	 * Used by tridents, the Sanguinesti staff, Tumeken's shadow, the scythe and most powered staves.
	 */
	private static final Pattern CHARGES_PATTERN = Pattern.compile(
		"^Your (.+?) (?:has|have) (no|one|[\\d,]+) charges?\\b", Pattern.CASE_INSENSITIVE);

	/**
	 * Blowpipe check: "Darts: Amethyst dart x 1,234. Scales: 5,678 (34.7%)."
	 * Non-toxic blowpipes (camphor, ironwood, rosewood) omit the scales part.
	 */
	private static final Pattern BLOWPIPE_PATTERN = Pattern.compile(
		"Darts: (?:None|(.+?) x ([\\d,]+))\\.(?:\\s*Scales: ([\\d,]+))?", Pattern.CASE_INSENSITIVE);

	private static final Type STATE_TYPE = new TypeToken<Map<String, StoredCharge>>()
	{
	}.getType();

	/** One remembered charge value, keyed by lower-case item name. */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	static class StoredCharge
	{
		int charges;
		long updatedAt;
		// Blowpipe only
		int dartItemId;
		int darts;
		boolean hasScales;
	}

	/** An item the player is carrying, passed in by the snapshot code. */
	@Value
	public static class HeldItem
	{
		int itemId;
		String name;
	}

	private final Client client;
	private final ConfigManager configManager;
	private final ItemManager itemManager;
	private final Gson gson;

	private Map<String, StoredCharge> state = new HashMap<>();

	@Inject
	ChargeTracker(Client client, ConfigManager configManager, ItemManager itemManager, Gson gson)
	{
		this.client = client;
		this.configManager = configManager;
		this.itemManager = itemManager;
		this.gson = gson;
	}

	/** Load the remembered charges for the current account. Call after login / profile change. */
	public void load()
	{
		state = new HashMap<>();
		final String json = configManager.getRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_CHARGE_STATE);
		if (json == null || json.isEmpty())
		{
			return;
		}
		try
		{
			Map<String, StoredCharge> loaded = gson.fromJson(json, STATE_TYPE);
			if (loaded != null)
			{
				state = new HashMap<>(loaded);
			}
			log.debug("Loaded {} remembered charge values", state.size());
		}
		catch (JsonParseException e)
		{
			log.warn("Discarding unreadable charge state", e);
		}
	}

	private void save()
	{
		configManager.setRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_CHARGE_STATE, gson.toJson(state));
	}

	/** Feed every game message here; check messages update the remembered values. */
	public void onGameMessage(String rawMessage)
	{
		final String message = Text.removeTags(rawMessage);

		final Matcher bp = BLOWPIPE_PATTERN.matcher(message);
		if (bp.find())
		{
			handleBlowpipeCheck(bp);
			return;
		}

		final Matcher m = CHARGES_PATTERN.matcher(message);
		if (m.find())
		{
			final String key = normalize(m.group(1));
			if (itemChargeKey(key) != null)
			{
				// Owned by the Item Charges plugin; don't keep a second, possibly stale copy
				return;
			}
			final int charges = parseCount(m.group(2));
			state.put(key, new StoredCharge(charges, System.currentTimeMillis(), 0, 0, false));
			save();
			log.debug("Charges for '{}' = {}", key, charges);
		}
	}

	private void handleBlowpipe(String blowpipeName, int dartItemId, int darts, Integer scales)
	{
		final StoredCharge s = new StoredCharge(
			scales != null ? scales : darts,
			System.currentTimeMillis(),
			dartItemId,
			darts,
			scales != null);
		state.put(normalize(blowpipeName), s);
		save();
		log.debug("Blowpipe '{}': darts={} (item {}), scales={}", blowpipeName, darts, dartItemId, scales);
	}

	private void handleBlowpipeCheck(Matcher bp)
	{
		final String blowpipe = findHeldBlowpipe();
		if (blowpipe == null)
		{
			log.debug("Blowpipe check message but no blowpipe is carried");
			return;
		}

		final String dartName = bp.group(1);
		final int darts = bp.group(2) != null ? parseCount(bp.group(2)) : 0;
		final Integer scales = bp.group(3) != null ? parseCount(bp.group(3)) : null;
		final int dartItemId = dartName != null ? findItemIdByName(dartName) : -1;
		if (dartName != null && dartItemId == -1)
		{
			log.warn("Could not resolve dart item '{}'; dart usage will not be priced", dartName);
		}
		handleBlowpipe(blowpipe, dartItemId, darts, scales);
	}

	/**
	 * Add charge readings for everything carried, and add blowpipe darts/scales to the item map
	 * as if they were in the inventory, so their consumption is priced like any other item.
	 */
	public void capture(List<HeldItem> held, Map<Integer, Long> items, Map<String, ChargeReading> out)
	{
		final long now = System.currentTimeMillis();
		final Set<String> seen = new HashSet<>();

		for (HeldItem h : held)
		{
			final String name = h.getName();
			final String key = normalize(name);
			if (!seen.add(key) || isUncharged(key))
			{
				continue;
			}

			// 1. Jewellery etc. tracked live by the Item Charges plugin
			final String icKey = itemChargeKey(key);
			if (icKey != null)
			{
				final Integer v = configManager.getRSProfileConfiguration(ITEM_CHARGE_GROUP, icKey, Integer.class);
				out.put("itemcharge:" + icKey, new ChargeReading("itemcharge:" + icKey, name, h.getItemId(),
					v == null ? -1 : v, ChargeReading.Source.ITEM_CHARGES_PLUGIN, now, false));
				continue;
			}

			final StoredCharge s = state.get(key);

			// 2. Blowpipes: darts and scales become virtual items
			if (key.contains("blowpipe"))
			{
				if (s == null)
				{
					out.put(key, new ChargeReading(key, name, h.getItemId(), -1, ChargeReading.Source.CHECK_MESSAGE, 0, true));
					continue;
				}
				if (s.getDartItemId() > 0 && s.getDarts() > 0)
				{
					items.merge(s.getDartItemId(), (long) s.getDarts(), Long::sum);
				}
				if (s.isHasScales() && s.getCharges() > 0)
				{
					items.merge(ItemID.SNAKEBOSS_SCALE, (long) s.getCharges(), Long::sum);
				}
				final String label = name + (s.isHasScales() ? " (scales)" : " (darts)");
				out.put(key, new ChargeReading(key, label, h.getItemId(), s.getCharges(),
					ChargeReading.Source.CHECK_MESSAGE, s.getUpdatedAt(), true));
				continue;
			}

			// 3. Anything we've seen a "has N charges" message for, or that we know how to price
			if (s != null)
			{
				out.put(key, new ChargeReading(key, name, h.getItemId(), s.getCharges(),
					ChargeReading.Source.CHECK_MESSAGE, s.getUpdatedAt(), false));
			}
			else if (ChargeRecipes.forName(name) != null)
			{
				out.put(key, new ChargeReading(key, name, h.getItemId(), -1,
					ChargeReading.Source.CHECK_MESSAGE, 0, false));
			}
		}
	}

	private String findHeldBlowpipe()
	{
		// Prefer the equipped one, then the inventory
		for (int containerId : new int[]{InventoryID.WORN, InventoryID.INV})
		{
			final ItemContainer c = client.getItemContainer(containerId);
			if (c == null)
			{
				continue;
			}
			for (Item item : c.getItems())
			{
				if (item.getId() <= 0)
				{
					continue;
				}
				final String name = itemManager.getItemComposition(item.getId()).getName();
				final String lower = normalize(name);
				if (lower.contains("blowpipe") && !isUncharged(lower))
				{
					return name;
				}
			}
		}
		return null;
	}

	private int findItemIdByName(String name)
	{
		for (ItemPrice p : itemManager.search(name))
		{
			if (p.getName().equalsIgnoreCase(name))
			{
				return p.getId();
			}
		}
		return -1;
	}

	static String itemChargeKey(String lowerName)
	{
		for (Map.Entry<String, String> e : ITEM_CHARGE_KEYS.entrySet())
		{
			if (lowerName.startsWith(e.getKey()))
			{
				return e.getValue();
			}
		}
		return null;
	}

	private static boolean isUncharged(String lowerName)
	{
		return lowerName.startsWith("uncharged") || lowerName.contains("(uncharged)") || lowerName.contains("(empty)");
	}

	static String normalize(String name)
	{
		return name.trim().toLowerCase(Locale.ROOT);
	}

	static int parseCount(String s)
	{
		if ("no".equalsIgnoreCase(s))
		{
			return 0;
		}
		if ("one".equalsIgnoreCase(s))
		{
			return 1;
		}
		try
		{
			return Integer.parseInt(s.replace(",", ""));
		}
		catch (NumberFormatException e)
		{
			return -1;
		}
	}
}
