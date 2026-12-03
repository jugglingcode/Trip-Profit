package com.tripprofit.export;

import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.ProfitResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.Value;
import net.runelite.client.util.QuantityFormatter;

/**
 * Picks the biggest costs and gains of a session. Shared by history summaries, the Discord
 * message and the image so all three agree on what "top" means.
 * Charge usage counts as a cost alongside items (e.g. a trident's charges).
 */
public final class TopItems
{
	@Value
	public static class Line
	{
		int itemId;
		String name;
		/** "x80", "4 doses", "120 charges". */
		String quantity;
		long geValue;
	}

	private TopItems()
	{
	}

	public static List<Line> topUsed(ProfitResult r, int limit)
	{
		final List<Line> lines = new ArrayList<>();
		for (ItemDelta d : r.getUsed())
		{
			lines.add(toLine(d));
		}
		for (ChargeUsage c : r.getCharges())
		{
			if (c.isValued() && c.getGeValue() > 0)
			{
				lines.add(new Line(c.getItemId(), c.getName(),
					QuantityFormatter.formatNumber(c.getUsed()) + " charges", c.getGeValue()));
			}
		}
		return top(lines, limit);
	}

	public static List<Line> topGained(ProfitResult r, int limit)
	{
		final List<Line> lines = new ArrayList<>();
		for (ItemDelta d : r.getGained())
		{
			lines.add(toLine(d));
		}
		return top(lines, limit);
	}

	private static Line toLine(ItemDelta d)
	{
		final String qty = d.getUnit() != null
			? QuantityFormatter.formatNumber(d.getQuantity()) + " " + d.getUnit()
			: "x" + QuantityFormatter.formatNumber(d.getQuantity());
		return new Line(d.getItemId(), d.getName(), qty, d.getGeValue());
	}

	private static List<Line> top(List<Line> lines, int limit)
	{
		lines.sort(Comparator.comparingLong(Line::getGeValue).reversed());
		return new ArrayList<>(lines.subList(0, Math.min(limit, lines.size())));
	}
}
