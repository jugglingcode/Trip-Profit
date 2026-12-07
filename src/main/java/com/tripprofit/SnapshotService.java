package com.tripprofit;

import com.tripprofit.charges.ChargeTracker;
import com.tripprofit.model.ChargeReading;
import com.tripprofit.model.Snapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.ParamID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.client.game.ItemManager;

/**
 * Captures a {@link Snapshot} of everything the player is carrying. Client thread only.
 */
@Slf4j
@Singleton
public class SnapshotService
{
	/** What was captured, for the status line in the panel. */
	@Value
	public static class Capture
	{
		Snapshot snapshot;
		int itemTypes;
		int pouchRuneStacks;
		boolean quiver;
		boolean lootingBag;
		/** When the looting bag contents used were last seen (epoch ms), 0 if not used. */
		long lootingBagUpdatedAt;
		int chargedItems;
	}

	private final Client client;
	private final ItemManager itemManager;
	private final RunePouchReader runePouchReader;
	private final LootingBagCache lootingBagCache;
	private final ChargeTracker chargeTracker;
	private final TripProfitConfig config;

	@Inject
	SnapshotService(Client client, ItemManager itemManager, RunePouchReader runePouchReader,
		LootingBagCache lootingBagCache, ChargeTracker chargeTracker, TripProfitConfig config)
	{
		this.client = client;
		this.itemManager = itemManager;
		this.runePouchReader = runePouchReader;
		this.lootingBagCache = lootingBagCache;
		this.chargeTracker = chargeTracker;
		this.config = config;
	}

	public Capture capture()
	{
		final Map<Integer, Long> items = new LinkedHashMap<>();
		final Map<String, ChargeReading> charges = new LinkedHashMap<>();
		final List<ChargeTracker.HeldItem> held = new ArrayList<>();

		final ItemContainer inventory = client.getItemContainer(InventoryID.INV);
		final ItemContainer worn = client.getItemContainer(InventoryID.WORN);
		addContainer(inventory, items, held);
		addContainer(worn, items, held);

		// Rune pouch: contents live in varbits, only meaningful while a pouch is in the inventory
		int pouchStacks = 0;
		if (contains(inventory, RunePouchReader::isRunePouch))
		{
			pouchStacks = runePouchReader.addContents(items);
		}

		// Dizana's quiver: ammo is stored in two varps rather than a container. Same check
		// RuneLite's Ammo plugin uses: the worn cape has param QUIVER_AMMO_AVAILABLE == 1.
		boolean quiver = false;
		if (worn != null)
		{
			final Item cape = worn.getItem(EquipmentInventorySlot.CAPE.getSlotIdx());
			if (cape != null && cape.getId() > 0
				&& itemManager.getItemComposition(cape.getId()).getIntValue(ParamID.QUIVER_AMMO_AVAILABLE) == 1)
			{
				final int ammoId = client.getVarpValue(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO);
				final int ammoCount = client.getVarpValue(VarPlayerID.DIZANAS_QUIVER_TEMP_AMMO_AMOUNT);
				if (ammoId > 0 && ammoCount > 0)
				{
					items.merge(itemManager.canonicalize(ammoId), (long) ammoCount, Long::sum);
					quiver = true;
				}
			}
		}

		// Looting bag: read from the cache of the last time the game sent its contents, because
		// the live container is only populated some of the time (see LootingBagCache)
		boolean lootingBag = false;
		if (config.includeLootingBag() && lootingBagCache.isKnown()
			&& contains(inventory, id -> id == ItemID.LOOTING_BAG || id == ItemID.LOOTING_BAG_OPEN))
		{
			for (Map.Entry<Integer, Long> e : lootingBagCache.getItems().entrySet())
			{
				items.merge(itemManager.canonicalize(e.getKey()), e.getValue(), Long::sum);
			}
			lootingBag = true;
		}

		if (config.trackCharges())
		{
			chargeTracker.capture(held, items, charges);
		}

		final Snapshot snapshot = new Snapshot(System.currentTimeMillis(), items, charges);
		log.debug("Snapshot: {} item types, pouch stacks {}, quiver {}, looting bag {}, charged items {}",
			items.size(), pouchStacks, quiver, lootingBag, charges.size());
		return new Capture(snapshot, items.size(), pouchStacks, quiver, lootingBag,
			lootingBag ? lootingBagCache.getUpdatedAt() : 0, charges.size());
	}

	private void addContainer(ItemContainer container, Map<Integer, Long> items, List<ChargeTracker.HeldItem> held)
	{
		if (container == null)
		{
			return;
		}
		for (Item item : container.getItems())
		{
			final int id = item.getId();
			final int qty = item.getQuantity();
			if (id <= 0 || qty <= 0)
			{
				continue;
			}
			final ItemComposition comp = itemManager.getItemComposition(id);
			if (comp.getPlaceholderTemplateId() != -1)
			{
				continue; // placeholders aren't real items
			}
			// canonicalize: noted → unnoted and worn variants → base item, so noting
			// or un-noting something at a bank mid-session isn't counted as profit/loss
			items.merge(itemManager.canonicalize(id), (long) qty, Long::sum);
			if (held != null)
			{
				held.add(new ChargeTracker.HeldItem(id, comp.getName()));
			}
		}
	}

	private interface IdTest
	{
		boolean test(int id);
	}

	private static boolean contains(ItemContainer container, IdTest test)
	{
		if (container == null)
		{
			return false;
		}
		for (Item item : container.getItems())
		{
			if (test.test(item.getId()))
			{
				return true;
			}
		}
		return false;
	}
}
