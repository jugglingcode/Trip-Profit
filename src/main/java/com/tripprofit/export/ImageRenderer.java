package com.tripprofit.export;

import com.tripprofit.Formats;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Paints a dark, card-style summary of a session, meant for pasting into Discord or Twitter.
 *
 * <p>This class only draws. Item icons are passed in through {@code icons} (item id → image,
 * or null), so it can be used and tested without a running client; {@link ExportService}
 * takes care of waiting for RuneLite's asynchronously loaded icons first.</p>
 *
 * <p>The image is opaque RGB on purpose: transparent PNGs often paste with a black
 * background on Windows.</p>
 */
public final class ImageRenderer
{
	private static final int WIDTH = 480;
	private static final int PAD = 18;
	private static final int ROW_H = 30;
	private static final int TOP_N = 5;

	private static final Color BG = new Color(0x17, 0x17, 0x17);
	private static final Color CARD = new Color(0x22, 0x22, 0x22);
	private static final Color BORDER = new Color(0x33, 0x33, 0x33);
	private static final Color TEXT = new Color(0xE8, 0xE8, 0xE8);
	private static final Color MUTED = new Color(0x9A, 0x9A, 0x9A);
	private static final Color DIM = new Color(0x66, 0x66, 0x66);

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm");
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

	private ImageRenderer()
	{
	}

	/**
	 * @param regular  body font (RuneLite passes the RuneScape font)
	 * @param bold     heading font
	 */
	public static BufferedImage paint(SessionRecord record, IntFunction<BufferedImage> icons, ZoneId zone,
		Font regular, Font bold)
	{
		final ProfitResult r = record.getResult();
		final List<TopItems.Line> gained = TopItems.topGained(r, TOP_N);
		final List<TopItems.Line> used = TopItems.topUsed(r, TOP_N);
		final int listRows = Math.max(1, Math.max(gained.size(), used.size()));

		final int headerH = 58;
		final int netH = 78;
		final int totalsH = 52;
		final int listH = 26 + listRows * ROW_H;
		final int footerH = 24;
		final int height = PAD + headerH + netH + totalsH + 14 + listH + footerH + PAD;

		final BufferedImage img = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_RGB);
		final Graphics2D g = img.createGraphics();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);

			g.setColor(BG);
			g.fillRect(0, 0, WIDTH, height);

			final int x = PAD;
			final int w = WIDTH - PAD * 2;
			int y = PAD;

			// Header: title + account, then date/duration, with a gold accent bar
			g.setColor(Formats.GOLD);
			g.fillRoundRect(x, y + 2, 4, 40, 4, 4);
			g.setFont(bold.deriveFont(20f));
			// Title: the session's name if it has one, trimmed to leave room for the account name
			int accountW = 0;
			if (record.getAccount() != null && !record.getAccount().isEmpty())
			{
				g.setFont(bold.deriveFont(15f));
				accountW = g.getFontMetrics().stringWidth(record.getAccount()) + 12;
				g.setFont(bold.deriveFont(20f));
			}
			g.drawString(fit(g.getFontMetrics(), record.hasName() ? record.getName() : "Trip Profit", w - 14 - accountW),
				x + 14, y + 20);
			if (record.getAccount() != null && !record.getAccount().isEmpty())
			{
				g.setFont(bold.deriveFont(15f));
				g.setColor(TEXT);
				drawRight(g, record.getAccount(), x + w, y + 20);
			}
			g.setFont(regular.deriveFont(15f));
			g.setColor(MUTED);
			final String when = DATE.format(Instant.ofEpochMilli(r.getStartTime()).atZone(zone))
				+ " - " + CLOCK.format(Instant.ofEpochMilli(r.getEndTime()).atZone(zone))
				+ "   ·   " + Formats.duration(r.getDurationMillis());
			g.drawString(when, x + 14, y + 40);
			y += headerH;

			// Net profit block
			card(g, x, y, w, netH - 10);
			g.setFont(bold.deriveFont(13f));
			g.setColor(MUTED);
			g.drawString("NET PROFIT (GE)", x + 14, y + 22);
			g.setFont(bold.deriveFont(32f));
			g.setColor(Formats.colorFor(r.getNetGe()));
			g.drawString(Formats.signedGp(r.getNetGe()) + " gp", x + 14, y + 56);

			g.setFont(regular.deriveFont(15f));
			g.setColor(MUTED);
			drawRight(g, "HA", x + w - 90, y + 30);
			g.setColor(Formats.colorFor(r.getNetHa()));
			drawRight(g, Formats.signedGp(r.getNetHa()), x + w - 14, y + 30);
			if (r.getNetGePerHour() != 0)
			{
				g.setColor(MUTED);
				drawRight(g, "GP/hr", x + w - 90, y + 52);
				g.setColor(Formats.colorFor(r.getNetGePerHour()));
				drawRight(g, Formats.signedGp(r.getNetGePerHour()), x + w - 14, y + 52);
			}
			y += netH;

			// Totals: four small tiles
			final int gap = 8;
			final int tileW = (w - gap * 3) / 4;
			tile(g, regular, bold, x, y, tileW, "GE gained", r.getGeGained(), Formats.PROFIT);
			tile(g, regular, bold, x + (tileW + gap), y, tileW, "GE used", r.getGeUsed(), Formats.LOSS);
			tile(g, regular, bold, x + (tileW + gap) * 2, y, tileW, "HA gained", r.getHaGained(), Formats.PROFIT);
			tile(g, regular, bold, x + (tileW + gap) * 3, y, tileW, "HA used", r.getHaUsed(), Formats.LOSS);
			y += totalsH + 14;

			// Top gained / top used side by side
			final int colW = (w - 12) / 2;
			list(g, regular, bold, icons, x, y, colW, listH, "Top gained", gained, Formats.PROFIT, "+");
			list(g, regular, bold, icons, x + colW + 12, y, colW, listH, "Top used", used, Formats.LOSS, "-");
			y += listH;

			g.setFont(regular.deriveFont(12f));
			g.setColor(DIM);
			drawRight(g, "RuneLite · Trip Profit", x + w, y + 18);
		}
		finally
		{
			g.dispose();
		}
		return img;
	}

	private static void card(Graphics2D g, int x, int y, int w, int h)
	{
		g.setColor(CARD);
		g.fillRoundRect(x, y, w, h, 10, 10);
		g.setColor(BORDER);
		g.setStroke(new BasicStroke(1f));
		g.drawRoundRect(x, y, w - 1, h - 1, 10, 10);
	}

	private static void tile(Graphics2D g, Font regular, Font bold, int x, int y, int w,
		String label, long value, Color color)
	{
		card(g, x, y, w, 46);
		g.setFont(regular.deriveFont(12f));
		g.setColor(MUTED);
		g.drawString(label, x + 10, y + 17);
		g.setFont(bold.deriveFont(16f));
		g.setColor(value == 0 ? TEXT : color);
		g.drawString(Formats.gp(value), x + 10, y + 37);
	}

	private static void list(Graphics2D g, Font regular, Font bold, IntFunction<BufferedImage> icons,
		int x, int y, int w, int h, String title, List<TopItems.Line> lines, Color color, String sign)
	{
		card(g, x, y, w, h);
		g.setFont(bold.deriveFont(14f));
		g.setColor(TEXT);
		g.drawString(title, x + 10, y + 18);

		int rowY = y + 26;
		if (lines.isEmpty())
		{
			g.setFont(regular.deriveFont(13f));
			g.setColor(DIM);
			g.drawString("Nothing", x + 10, rowY + 19);
			return;
		}

		for (TopItems.Line l : lines)
		{
			final BufferedImage icon = icons.apply(l.getItemId());
			if (icon != null)
			{
				// RuneLite item icons are 36x32; draw slightly smaller to fit the row
				g.drawImage(icon, x + 6, rowY, 30, 27, null);
			}

			final String value = sign + Formats.gp(l.getGeValue());
			g.setFont(bold.deriveFont(13f));
			final int valueW = g.getFontMetrics().stringWidth(value);
			g.setColor(color);
			drawRight(g, value, x + w - 8, rowY + 13);

			final int textX = x + 40;
			final int maxNameW = (x + w - 8 - valueW - 6) - textX;
			g.setFont(regular.deriveFont(13f));
			g.setColor(TEXT);
			g.drawString(fit(g.getFontMetrics(), l.getName(), maxNameW), textX, rowY + 13);
			g.setFont(regular.deriveFont(12f));
			g.setColor(MUTED);
			g.drawString(fit(g.getFontMetrics(), l.getQuantity(), w - 48), textX, rowY + 26);
			rowY += ROW_H;
		}
	}

	private static void drawRight(Graphics2D g, String s, int right, int baseline)
	{
		g.drawString(s, right - g.getFontMetrics().stringWidth(s), baseline);
	}

	/** Truncate with an ellipsis to fit {@code maxW} pixels. */
	private static String fit(FontMetrics fm, String s, int maxW)
	{
		if (fm.stringWidth(s) <= maxW)
		{
			return s;
		}
		final String ell = "..."; // ASCII: the RuneScape font lacks the ellipsis glyph
		int end = s.length();
		while (end > 0 && fm.stringWidth(s.substring(0, end) + ell) > maxW)
		{
			end--;
		}
		return s.substring(0, end) + ell;
	}
}
