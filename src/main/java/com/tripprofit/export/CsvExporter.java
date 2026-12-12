package com.tripprofit.export;

import com.tripprofit.Formats;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Spreadsheet-friendly CSV of one session.
 *
 * <p>Layout: a few metadata rows, a blank row, one table of every item that changed, a blank
 * row, then the summary totals. Signs are chosen so that summing the "Total GE" column gives
 * the net GE profit: used items and charges are negative, gains positive. Numbers are written
 * raw (no thousands separators) so Excel/Sheets treat them as numbers.</p>
 */
public final class CsvExporter
{
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

	private CsvExporter()
	{
	}

	public static String toCsv(SessionRecord record, ZoneId zone)
	{
		final ProfitResult r = record.getResult();
		final StringBuilder sb = new StringBuilder();

		row(sb, "Trip Profit session");
		row(sb, "Name", text(record.getName()));
		row(sb, "Account", text(record.getAccount()));
		row(sb, "Start", time(r.getStartTime(), zone));
		row(sb, "End", time(r.getEndTime(), zone));
		row(sb, "Duration", Formats.duration(r.getDurationMillis()));
		sb.append("\r\n");

		row(sb, ITEM_HEADER);
		for (String[] fields : itemRows(r))
		{
			row(sb, fields);
		}
		sb.append("\r\n");

		if (!record.getKills().isEmpty())
		{
			row(sb, "Kills");
			row(sb, KILL_HEADER);
			for (KillEntry k : record.getKills())
			{
				row(sb, killFields(k));
			}
			sb.append("\r\n");
		}

		row(sb, "Summary", "", "", "", "", "", "GE", "HA");
		totals(sb, "Total gained", r.getGeGained(), r.getHaGained());
		totals(sb, "Total used (incl. charges)", r.getGeUsed(), r.getHaUsed());
		totals(sb, "of which charges", r.getGeChargeCost(), r.getHaChargeCost());
		totals(sb, "Net profit", r.getNetGe(), r.getNetHa());
		if (r.getNetGePerHour() != 0)
		{
			row(sb, "Net profit per hour", "", "", "", "", "", Long.toString(r.getNetGePerHour()), "");
		}
		return sb.toString();
	}

	/**
	 * Several sessions in one spreadsheet, oldest first:
	 * <ol>
	 *   <li>a <b>Sessions</b> table, one row per session plus a Total row;</li>
	 *   <li>an <b>Items</b> table with every changed item of every session, keyed by the
	 *   session number from the first table (handy for pivot tables / SUMIF).</li>
	 * </ol>
	 */
	public static String toCsv(List<SessionRecord> records, ZoneId zone)
	{
		final List<SessionRecord> sorted = SessionSort.oldestFirst(records);
		final StringBuilder sb = new StringBuilder();

		row(sb, "Trip Profit export", sorted.size() + " sessions");
		sb.append("\r\n");

		row(sb, "Sessions");
		row(sb, "Session", "Name", "Account", "Start", "End", "Duration",
			"GE Gained", "GE Used", "HA Gained", "HA Used", "Net GE", "Net HA");
		long ms = 0, geGained = 0, geUsed = 0, haGained = 0, haUsed = 0;
		int n = 1;
		for (SessionRecord rec : sorted)
		{
			final ProfitResult r = rec.getResult();
			row(sb, Integer.toString(n++), text(rec.getName()), text(rec.getAccount()),
				time(r.getStartTime(), zone), time(r.getEndTime(), zone), Formats.duration(r.getDurationMillis()),
				Long.toString(r.getGeGained()), Long.toString(r.getGeUsed()),
				Long.toString(r.getHaGained()), Long.toString(r.getHaUsed()),
				Long.toString(r.getNetGe()), Long.toString(r.getNetHa()));
			ms += r.getDurationMillis();
			geGained += r.getGeGained();
			geUsed += r.getGeUsed();
			haGained += r.getHaGained();
			haUsed += r.getHaUsed();
		}
		row(sb, "Total", "", "", "", "", Formats.duration(ms),
			Long.toString(geGained), Long.toString(geUsed), Long.toString(haGained), Long.toString(haUsed),
			Long.toString(geGained - geUsed), Long.toString(haGained - haUsed));
		sb.append("\r\n");

		boolean anyKills = false;
		for (SessionRecord rec : sorted)
		{
			anyKills |= !rec.getKills().isEmpty();
		}
		if (anyKills)
		{
			row(sb, "Kills");
			final String[] killHeader = new String[KILL_HEADER.length + 1];
			killHeader[0] = "Session";
			System.arraycopy(KILL_HEADER, 0, killHeader, 1, KILL_HEADER.length);
			row(sb, killHeader);
			int s = 1;
			for (SessionRecord rec : sorted)
			{
				for (KillEntry k : rec.getKills())
				{
					final String[] fields = killFields(k);
					final String[] withSession = new String[fields.length + 1];
					withSession[0] = Integer.toString(s);
					System.arraycopy(fields, 0, withSession, 1, fields.length);
					row(sb, withSession);
				}
				s++;
			}
			sb.append("\r\n");
		}

		row(sb, "Items");
		final String[] header = new String[ITEM_HEADER.length + 2];
		header[0] = "Session";
		header[1] = "Account";
		System.arraycopy(ITEM_HEADER, 0, header, 2, ITEM_HEADER.length);
		row(sb, header);
		n = 1;
		for (SessionRecord rec : sorted)
		{
			for (String[] fields : itemRows(rec.getResult()))
			{
				final String[] withSession = new String[fields.length + 2];
				withSession[0] = Integer.toString(n);
				withSession[1] = text(rec.getAccount());
				System.arraycopy(fields, 0, withSession, 2, fields.length);
				row(sb, withSession);
			}
			n++;
		}
		return sb.toString();
	}

	private static final String[] KILL_HEADER = {"Killed", "Type", "Count", "Combat Level", "Loot GE", "Loot HA"};

	private static String[] killFields(KillEntry k)
	{
		return new String[]{
			text(k.getName()),
			k.getType() == KillEntry.Type.NPC ? "Kill" : k.getType() == KillEntry.Type.EVENT ? "Event" : "Pickpocket",
			Integer.toString(k.getCount()),
			k.getCombatLevel() > 0 ? Integer.toString(k.getCombatLevel()) : "",
			Long.toString(k.getLootGe()),
			Long.toString(k.getLootHa())};
	}

	private static final String[] ITEM_HEADER = {
		"Type", "Item", "Quantity Change", "Unit", "GE Price (each)", "HA Price (each)", "Total GE", "Total HA"
	};

	/** Gained, then used, then charge rows, matching {@link #ITEM_HEADER}. */
	private static List<String[]> itemRows(ProfitResult r)
	{
		final List<String[]> rows = new ArrayList<>();
		for (ItemDelta d : r.getGained())
		{
			rows.add(itemFields("Gained", d, 1));
		}
		for (ItemDelta d : r.getUsed())
		{
			rows.add(itemFields("Used", d, -1));
		}
		for (ChargeUsage c : r.getCharges())
		{
			final boolean known = c.getStartCharges() >= 0 && c.getEndCharges() >= 0;
			rows.add(new String[]{
				"Charges",
				text(c.getName()),
				known ? Long.toString(-c.getUsed()) : "",
				"charges",
				c.isValued() ? each(c.getGeValue(), c.getUsed()) : "",
				c.isValued() ? each(c.getHaValue(), c.getUsed()) : "",
				c.isValued() ? Long.toString(-c.getGeValue()) : "",
				c.isValued() ? Long.toString(-c.getHaValue()) : ""});
		}
		return rows;
	}

	private static String[] itemFields(String type, ItemDelta d, int sign)
	{
		return new String[]{
			type,
			text(d.getName()),
			Long.toString(sign * d.getQuantity()),
			d.getUnit() == null ? "" : d.getUnit(),
			each(d.getGeValue(), d.getQuantity()),
			each(d.getHaValue(), d.getQuantity()),
			Long.toString(sign * d.getGeValue()),
			Long.toString(sign * d.getHaValue())};
	}

	private static void totals(StringBuilder sb, String label, long ge, long ha)
	{
		row(sb, label, "", "", "", "", "", Long.toString(ge), Long.toString(ha));
	}

	/** Unit price; for dose/charge groups this is the average per dose/charge. */
	private static String each(long total, long qty)
	{
		return qty == 0 ? "" : Long.toString(Math.round((double) total / qty));
	}

	private static String time(long epochMs, ZoneId zone)
	{
		return TIME.format(Instant.ofEpochMilli(epochMs).atZone(zone));
	}

	private static void row(StringBuilder sb, String... fields)
	{
		for (int i = 0; i < fields.length; i++)
		{
			if (i > 0)
			{
				sb.append(',');
			}
			sb.append(escape(fields[i]));
		}
		sb.append("\r\n"); // RFC 4180 line endings; Excel and Sheets both accept them
	}

	/** Text cells: neutralise leading formula characters so a name can't run as a formula. */
	private static String text(String s)
	{
		if (s == null)
		{
			return "";
		}
		if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0)
		{
			return "'" + s;
		}
		return s;
	}

	public static String escape(String s)
	{
		if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0)
		{
			return '"' + s.replace("\"", "\"\"") + '"';
		}
		return s;
	}
}
