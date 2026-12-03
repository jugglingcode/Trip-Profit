package com.tripprofit.export;

import com.tripprofit.Formats;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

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
		row(sb, "Account", text(record.getAccount()));
		row(sb, "Start", time(r.getStartTime(), zone));
		row(sb, "End", time(r.getEndTime(), zone));
		row(sb, "Duration", Formats.duration(r.getDurationMillis()));
		sb.append("\r\n");

		row(sb, "Type", "Item", "Quantity Change", "Unit", "GE Price (each)", "HA Price (each)", "Total GE", "Total HA");
		for (ItemDelta d : r.getGained())
		{
			itemRow(sb, "Gained", d, 1);
		}
		for (ItemDelta d : r.getUsed())
		{
			itemRow(sb, "Used", d, -1);
		}
		for (ChargeUsage c : r.getCharges())
		{
			final boolean known = c.getStartCharges() >= 0 && c.getEndCharges() >= 0;
			row(sb,
				"Charges",
				text(c.getName()),
				known ? Long.toString(-c.getUsed()) : "",
				"charges",
				c.isValued() ? each(c.getGeValue(), c.getUsed()) : "",
				c.isValued() ? each(c.getHaValue(), c.getUsed()) : "",
				c.isValued() ? Long.toString(-c.getGeValue()) : "",
				c.isValued() ? Long.toString(-c.getHaValue()) : "");
		}
		sb.append("\r\n");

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

	private static void itemRow(StringBuilder sb, String type, ItemDelta d, int sign)
	{
		row(sb,
			type,
			text(d.getName()),
			Long.toString(sign * d.getQuantity()),
			d.getUnit() == null ? "" : d.getUnit(),
			each(d.getGeValue(), d.getQuantity()),
			each(d.getHaValue(), d.getQuantity()),
			Long.toString(sign * d.getGeValue()),
			Long.toString(sign * d.getHaValue()));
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
