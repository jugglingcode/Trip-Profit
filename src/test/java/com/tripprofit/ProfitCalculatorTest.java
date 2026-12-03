package com.tripprofit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import com.tripprofit.model.ChargeReading;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.Snapshot;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.api.gameval.ItemID;
import org.junit.Test;

public class ProfitCalculatorTest
{
	private static final int SHARK = 385;
	private static final int PRAYER_4 = 2434;
	private static final int PRAYER_3 = 139;
	private static final int PRAYER_1 = 143;
	private static final int DRAGON_BONES = 536;
	private static final int VIAL = 229;
	private static final int TRIDENT = 1;

	/** Fake prices: name, GE, HA, drinkable. */
	private static final class FakePrices implements PriceLookup
	{
		final Map<Integer, Object[]> data = new HashMap<>();

		FakePrices add(int id, String name, long ge, long ha, boolean drink)
		{
			data.put(id, new Object[]{name, ge, ha, drink});
			return this;
		}

		@Override
		public long gePrice(int id)
		{
			return data.containsKey(id) ? (long) data.get(id)[1] : 0;
		}

		@Override
		public long haPrice(int id)
		{
			return data.containsKey(id) ? (long) data.get(id)[2] : 0;
		}

		@Override
		public String name(int id)
		{
			return data.containsKey(id) ? (String) data.get(id)[0] : "Item " + id;
		}

		@Override
		public boolean isDrinkable(int id)
		{
			return data.containsKey(id) && (boolean) data.get(id)[3];
		}
	}

	private final FakePrices prices = new FakePrices()
		.add(SHARK, "Shark", 900, 300, false)
		.add(PRAYER_4, "Prayer potion(4)", 10_000, 100, true)
		.add(PRAYER_3, "Prayer potion(3)", 7_400, 80, true)
		.add(PRAYER_1, "Prayer potion(1)", 2_400, 30, true)
		.add(DRAGON_BONES, "Dragon bones", 2_500, 0, false)
		.add(VIAL, "Vial", 3, 1, false)
		.add(ItemID.COINS, "Coins", 1, 1, false)
		.add(TRIDENT, "Trident of the swamp", 0, 0, false)
		.add(ItemID.FIRERUNE, "Fire rune", 5, 7, false)
		.add(ItemID.CHAOSRUNE, "Chaos rune", 80, 54, false)
		.add(ItemID.DEATHRUNE, "Death rune", 200, 108, false)
		.add(ItemID.SNAKEBOSS_SCALE, "Zulrah's scales", 150, 0, false);

	private final ProfitCalculator calc = new ProfitCalculator();

	private static Snapshot snap(long time, long... idQty)
	{
		final Map<Integer, Long> items = new LinkedHashMap<>();
		for (int i = 0; i < idQty.length; i += 2)
		{
			items.put((int) idQty[i], idQty[i + 1]);
		}
		return new Snapshot(time, items, new LinkedHashMap<>());
	}

	@Test
	public void usedAndGainedItemsAndNet()
	{
		final Snapshot start = snap(0, SHARK, 20, ItemID.COINS, 1000);
		final Snapshot end = snap(60_000, SHARK, 12, ItemID.COINS, 1000, DRAGON_BONES, 5);

		final ProfitResult r = calc.calculate(start, end, prices, true, n -> false);

		assertEquals(1, r.getUsed().size());
		assertEquals(new ItemDelta(SHARK, "Shark", 8, null, 7200, 2400), r.getUsed().get(0));
		assertEquals(1, r.getGained().size());
		assertEquals(12_500, r.getGeGained());
		assertEquals(7_200, r.getGeUsed());
		assertEquals(5_300, r.getNetGe());
		assertEquals(0 - 2400, r.getNetHa());
	}

	@Test
	public void potionDosesAreGroupedAndNetIsExact()
	{
		// 3 x (4) = 12 doses → 1 x (4) + 1 x (3) + 1 x (1) = 8 doses, plus an ignored empty vial
		final Snapshot start = snap(0, PRAYER_4, 3);
		final Snapshot end = snap(1, PRAYER_4, 1, PRAYER_3, 1, PRAYER_1, 1, VIAL, 1);

		final ProfitResult r = calc.calculate(start, end, prices, true, n -> n.equalsIgnoreCase("vial"));

		assertEquals(1, r.getUsed().size());
		assertTrue(r.getGained().isEmpty());
		final ItemDelta d = r.getUsed().get(0);
		assertEquals("Prayer potion", d.getName());
		assertEquals(PRAYER_4, d.getItemId());
		assertEquals("doses", d.getUnit());
		assertEquals(4, d.getQuantity());
		// exact value change: -2 x 10,000 + 7,400 + 2,400 = -10,200
		assertEquals(10_200, d.getGeValue());
		assertEquals(-10_200, r.getNetGe());

		// Ungrouped, the same session shows four separate rows with the same net
		final ProfitResult raw = calc.calculate(start, end, prices, false, n -> n.equalsIgnoreCase("vial"));
		assertEquals(1, raw.getUsed().size());
		assertEquals(2, raw.getGained().size());
		assertEquals(-10_200, raw.getNetGe());
	}

	@Test
	public void chargesArePricedFromRecipe()
	{
		final Snapshot start = snap(1000);
		final Snapshot end = snap(5000);
		start.getCharges().put("trident of the swamp", new ChargeReading("trident of the swamp", "Trident of the swamp",
			TRIDENT, 2500, ChargeReading.Source.CHECK_MESSAGE, 900, false));
		end.getCharges().put("trident of the swamp", new ChargeReading("trident of the swamp", "Trident of the swamp",
			TRIDENT, 2400, ChargeReading.Source.CHECK_MESSAGE, 4000, false));

		final ProfitResult r = calc.calculate(start, end, prices, true, n -> false);

		assertEquals(1, r.getCharges().size());
		final ChargeUsage u = r.getCharges().get(0);
		assertEquals(100, u.getUsed());
		// per charge: 5 fire (25) + chaos (80) + death (200) + scale (150) = 455
		assertEquals(45_500, u.getGeValue());
		assertEquals(45_500, r.getGeUsed());
		assertEquals(-45_500, r.getNetGe());
		assertEquals(null, u.getNote());
	}

	@Test
	public void staleCheckIsFlagged()
	{
		final Snapshot start = snap(1000);
		final Snapshot end = snap(5000);
		final ChargeReading reading = new ChargeReading("trident of the swamp", "Trident of the swamp",
			TRIDENT, 2500, ChargeReading.Source.CHECK_MESSAGE, 900, false);
		start.getCharges().put(reading.getKey(), reading);
		end.getCharges().put(reading.getKey(), reading);

		final ProfitResult r = calc.calculate(start, end, prices, true, n -> false);

		assertEquals(1, r.getCharges().size());
		assertTrue(r.getCharges().get(0).getNote().startsWith("Not re-checked"));
	}

	@Test
	public void emptySessionIsEmpty()
	{
		final ProfitResult r = calc.calculate(snap(0, SHARK, 5), snap(1, SHARK, 5), prices, true, n -> false);
		assertTrue(r.isEmpty());
		assertEquals(0, r.getNetGe());
	}
}
