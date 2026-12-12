package com.tripprofit.export;

import com.tripprofit.Formats;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * A compact Discord message for one session.
 *
 * <p>Colour comes from Discord's {@code diff} code blocks: lines starting with {@code +} render
 * green and lines starting with {@code -} render red, which works everywhere (desktop, mobile)
 * with no bot or embed needed. Everything stays well under Discord's 2,000 character limit;
 * if a session somehow doesn't, the top lists are shortened until it fits.</p>
 */
public final class DiscordFormatter
{
	static final int DISCORD_LIMIT = 2000;
	private static final int NAME_WIDTH = 26;
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d, HH:mm");
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

	private DiscordFormatter()
	{
	}

	public static String format(SessionRecord record, ZoneId zone)
	{
		for (int top = 5; top >= 0; top--)
		{
			final String s = format(record, zone, top);
			if (s.length() <= DISCORD_LIMIT)
			{
				return s;
			}
		}
		return format(record, zone, 0);
	}

	static String format(SessionRecord record, ZoneId zone, int top)
	{
		final ProfitResult r = record.getResult();
		final StringBuilder sb = new StringBuilder();

		sb.append("**💰 ").append(record.hasName() ? escapeMarkdown(record.getName()) : "Trip Profit").append("**");
		if (record.getAccount() != null && !record.getAccount().isEmpty())
		{
			sb.append(" — ").append(record.getAccount());
		}
		sb.append('\n');
		sb.append('`')
			.append(DAY.format(Instant.ofEpochMilli(r.getStartTime()).atZone(zone)))
			.append(" → ")
			.append(CLOCK.format(Instant.ofEpochMilli(r.getEndTime()).atZone(zone)))
			.append("` · **").append(Formats.duration(r.getDurationMillis())).append("**\n");

		if (!record.getKills().isEmpty())
		{
			// "Kills: Vorkath x37 · Zulrah x3 (+2 more)"
			final List<KillEntry> kills = record.getKills();
			sb.append("**Kills:** ");
			for (int i = 0; i < Math.min(3, kills.size()); i++)
			{
				sb.append(i == 0 ? "" : " · ").append(escapeMarkdown(kills.get(i).getName()))
					.append(" x").append(kills.get(i).getCount());
			}
			if (kills.size() > 3)
			{
				sb.append(" (+").append(kills.size() - 3).append(" more)");
			}
			sb.append('\n');
		}

		sb.append("```diff\n");
		line(sb, sign(r.getNetGe()), "Net profit (GE)", Formats.signedGp(r.getNetGe())
			+ (r.getNetGePerHour() != 0 ? "  (" + Formats.signedGp(r.getNetGePerHour()) + "/hr)" : ""));
		line(sb, sign(r.getNetHa()), "Net profit (HA)", Formats.signedGp(r.getNetHa()));
		line(sb, ' ', "Gained", Formats.gp(r.getGeGained()) + " GE · " + Formats.gp(r.getHaGained()) + " HA");
		line(sb, ' ', "Used", Formats.gp(r.getGeUsed()) + " GE · " + Formats.gp(r.getHaUsed()) + " HA");
		sb.append("```");

		if (top > 0)
		{
			section(sb, "Top gained", TopItems.topGained(r, top), '+');
			section(sb, "Top used", TopItems.topUsed(r, top), '-');
		}
		return sb.toString();
	}

	private static void section(StringBuilder sb, String title, List<TopItems.Line> lines, char sign)
	{
		if (lines.isEmpty())
		{
			return;
		}
		sb.append("\n**").append(title).append("**\n```diff\n");
		for (TopItems.Line l : lines)
		{
			sb.append(sign).append(' ')
				.append(pad(Formats.gp(l.getGeValue()), 7, true)).append("  ")
				.append(truncate(l.getName(), NAME_WIDTH)).append(' ').append(l.getQuantity())
				.append('\n');
		}
		sb.append("```");
	}

	/** Stop characters like * _ ` in a session name from breaking the message's formatting. */
	static String escapeMarkdown(String s)
	{
		return s.replaceAll("([\\\\*_`~|>#\\[\\]])", "\\\\$1");
	}

	private static void line(StringBuilder sb, char sign, String label, String value)
	{
		sb.append(sign).append(' ').append(pad(label, 17, false)).append(value).append('\n');
	}

	private static char sign(long v)
	{
		return v > 0 ? '+' : v < 0 ? '-' : ' ';
	}

	private static String pad(String s, int width, boolean left)
	{
		if (s.length() >= width)
		{
			return s;
		}
		final StringBuilder p = new StringBuilder();
		for (int i = s.length(); i < width; i++)
		{
			p.append(' ');
		}
		return left ? p + s : s + p;
	}

	private static String truncate(String s, int max)
	{
		return s.length() <= max ? s : s.substring(0, max - 1) + "…";
	}
}
