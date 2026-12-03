package com.tripprofit;

import com.tripprofit.charges.ChargeRecipes;
import com.tripprofit.model.ChargeReading;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.Snapshot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Singleton;

/**
 * Turns two snapshots into a profit breakdown. Pure logic with no RuneLite calls, so the
 * maths can be unit-tested.
 *
 * <p>Net profit is exact by construction: every row's value is quantity delta × unit price,
 * so (gained − used) equals the change in the total value carried, plus charge costs.</p>
 */
@Singleton
public class ProfitCalculator
{
	/** "Prayer potion(4)", "Ring of dueling(8)", "Black mask (10)" → base name + count. */
	private static final Pattern DOSE_PATTERN = Pattern.compile("^(.*?)\\s*\\((\\d+)\\)$");

	/** Dose/charge group accumulated over all variants of one base item. */
	private static final class DoseGroup
	{
		String baseName;
		int repItemId = -1;
		int repDoses = -1;
		long netDoses;
		long ge;
		long ha;
		boolean drinkable;
	}

	public ProfitResult calculate(Snapshot start, Snapshot end, PriceLookup prices,
		boolean groupDoses, Predicate<String> isIgnored)
	{
		final List<ItemDelta> used = new ArrayList<>();
		final List<ItemDelta> gained = new ArrayList<>();
		final Map<String, DoseGroup> groups = new LinkedHashMap<>();

		final Set<Integer> ids = new LinkedHashSet<>(start.getItems().keySet());
		ids.addAll(end.getItems().keySet());

		for (int id : ids)
		{
			final long delta = end.quantity(id) - start.quantity(id);
			if (delta == 0)
			{
				continue;
			}

			final String name = prices.name(id);
			if (isIgnored.test(name))
			{
				continue;
			}

			final long ge = prices.gePrice(id);
			final long ha = prices.haPrice(id);

			if (groupDoses)
			{
				final Matcher m = DOSE_PATTERN.matcher(name);
				if (m.matches() && !m.group(1).isEmpty())
				{
					final int doses = Integer.parseInt(m.group(2));
					final DoseGroup g = groups.computeIfAbsent(m.group(1).toLowerCase(Locale.ROOT), k -> new DoseGroup());
					g.baseName = m.group(1);
					g.netDoses += delta * doses;
					g.ge += delta * ge;
					g.ha += delta * ha;
					if (doses > g.repDoses)
					{
						g.repDoses = doses;
						g.repItemId = id;
						g.drinkable = prices.isDrinkable(id);
					}
					continue;
				}
			}

			final long qty = Math.abs(delta);
			final ItemDelta row = new ItemDelta(id, name, qty, null, qty * ge, qty * ha);
			(delta < 0 ? used : gained).add(row);
		}

		for (DoseGroup g : groups.values())
		{
			final String unit = g.drinkable ? "doses" : "charges";
			// Classify by doses; if doses cancel out (e.g. a (4) became two (2)s) fall back to value
			final boolean isUsed = g.netDoses < 0 || (g.netDoses == 0 && g.ge < 0);
			if (g.netDoses == 0 && g.ge == 0)
			{
				continue;
			}
			final long qty = Math.abs(g.netDoses);
			if (isUsed)
			{
				used.add(new ItemDelta(g.repItemId, g.baseName, qty, unit, -g.ge, -g.ha));
			}
			else
			{
				gained.add(new ItemDelta(g.repItemId, g.baseName, qty, unit, g.ge, g.ha));
			}
		}

		final List<ChargeUsage> charges = calculateCharges(start, end, prices);

		final Comparator<ItemDelta> byValue = Comparator.comparingLong(ItemDelta::getGeValue).reversed()
			.thenComparing(ItemDelta::getName);
		used.sort(byValue);
		gained.sort(byValue);
		charges.sort(Comparator.comparingLong(ChargeUsage::getGeValue).reversed());

		long geUsed = 0, haUsed = 0, geGained = 0, haGained = 0, geCharge = 0, haCharge = 0;
		for (ItemDelta d : used)
		{
			geUsed += d.getGeValue();
			haUsed += d.getHaValue();
		}
		for (ItemDelta d : gained)
		{
			geGained += d.getGeValue();
			haGained += d.getHaValue();
		}
		for (ChargeUsage c : charges)
		{
			geCharge += c.getGeValue();
			haCharge += c.getHaValue();
		}

		return new ProfitResult(start.getTimestamp(), end.getTimestamp(), used, gained, charges,
			geUsed + geCharge, haUsed + haCharge, geGained, haGained, geCharge, haCharge);
	}

	private List<ChargeUsage> calculateCharges(Snapshot start, Snapshot end, PriceLookup prices)
	{
		final List<ChargeUsage> out = new ArrayList<>();
		final Set<String> keys = new HashSet<>(start.getCharges().keySet());
		keys.retainAll(end.getCharges().keySet()); // only items carried at both ends

		for (String key : keys)
		{
			final ChargeReading s = start.getCharges().get(key);
			final ChargeReading e = end.getCharges().get(key);
			final String name = e.getDisplayName();

			if (!s.isKnown() || !e.isKnown())
			{
				out.add(new ChargeUsage(e.getItemId(), name, s.getCharges(), e.getCharges(), 0, 0, 0, false,
					"Charges unknown: use 'Check' on it before Start and End"));
				continue;
			}

			final int usedCharges = s.getCharges() - e.getCharges();
			// A check-message value that wasn't refreshed during the session can't show usage
			final boolean stale = e.getSource() == ChargeReading.Source.CHECK_MESSAGE
				&& e.getUpdatedAt() <= start.getTimestamp();

			if (usedCharges == 0 && !stale)
			{
				continue;
			}

			long ge = 0, ha = 0;
			boolean valued = false;
			String note = null;

			if (e.isValuedAsItems())
			{
				note = "Darts/scales are counted in the item lists";
			}
			else
			{
				final ChargeRecipes.Recipe recipe = ChargeRecipes.forName(name);
				if (recipe != null)
				{
					double perGe = 0, perHa = 0;
					for (ChargeRecipes.Component c : recipe.getComponents())
					{
						perGe += c.getPerCharge() * prices.gePrice(c.getItemId());
						perHa += c.getPerCharge() * prices.haPrice(c.getItemId());
					}
					if (recipe.getSelfFractionPerCharge() > 0)
					{
						perGe += recipe.getSelfFractionPerCharge() * prices.gePrice(e.getItemId());
						perHa += recipe.getSelfFractionPerCharge() * prices.haPrice(e.getItemId());
					}
					ge = Math.round(perGe * usedCharges);
					ha = Math.round(perHa * usedCharges);
					valued = true;
				}
				else
				{
					note = "No price known for this item's charges";
				}
			}

			if (stale)
			{
				note = "Not re-checked since Start: 'Check' it before End";
			}

			out.add(new ChargeUsage(e.getItemId(), name, s.getCharges(), e.getCharges(), usedCharges, ge, ha, valued, note));
		}
		return out;
	}
}
