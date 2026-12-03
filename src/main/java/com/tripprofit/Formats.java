package com.tripprofit;

import java.awt.Color;
import net.runelite.client.util.QuantityFormatter;

/**
 * Number/duration formatting and colours shared by the panel and every exporter,
 * so the side panel, CSV, Discord text and image all show the same numbers the same way.
 */
public final class Formats
{
	public static final Color GOLD = new Color(0xFF, 0xB8, 0x1C);
	public static final Color PROFIT = new Color(0x4C, 0xC2, 0x5A);
	public static final Color LOSS = new Color(0xE0, 0x4B, 0x4B);

	private Formats()
	{
	}

	/** Compact gp: 1.23M, 45.6K, 999. */
	public static String gp(long v)
	{
		final String s = QuantityFormatter.quantityToStackSize(Math.abs(v));
		return v < 0 ? "-" + s : s;
	}

	/** Compact gp with an explicit + for positive values. */
	public static String signedGp(long v)
	{
		return v > 0 ? "+" + gp(v) : gp(v);
	}

	/** Full number with thousands separators. */
	public static String exact(long v)
	{
		return QuantityFormatter.formatNumber(v);
	}

	public static String duration(long ms)
	{
		final long totalSeconds = Math.max(0, ms / 1000);
		final long h = totalSeconds / 3600;
		final long m = (totalSeconds % 3600) / 60;
		final long s = totalSeconds % 60;
		return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
	}

	public static Color colorFor(long v)
	{
		return v > 0 ? PROFIT : v < 0 ? LOSS : Color.WHITE;
	}
}
