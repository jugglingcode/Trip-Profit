package com.tripprofit.export;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.tripprofit.Formats;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.kills.KillTally;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * Pretty-printed JSON of one session, for scripts, spreadsheets with JSON import, or your own
 * tools. Built explicitly (not by serializing the model classes) so the format is stable and
 * self-describing even if the plugin's internal classes change.
 *
 * <p>Shape:</p>
 * <pre>
 * { "name" (null if unnamed), "account", "start", "end" (ISO-8601 with offset), "durationSeconds", "duration",
 *   "totals": { geGained, geUsed, haGained, haUsed, geChargeCost, haChargeCost, netGe, netHa, netGePerHour },
 *   "gained": [ item... ], "used": [ item... ], "charges": [ charge... ], "kills": [ kill... ] }
 * item   = { itemId, name, quantity, unit (null for plain items), geEach, haEach, geTotal, haTotal }
 * charge = { itemId, name, startCharges, endCharges, used, valued, geTotal, haTotal, note }
 * kill   = { name, type (NPC/EVENT/PICKPOCKET), npcId, combatLevel, count, lootGe, lootHa }
 * </pre>
 * All values are positive from the row's point of view; "used" rows cost their totals.
 *
 * <p>Several sessions export as {@code { "sessionCount", "totals", "sessions": [ session... ] }},
 * where each session has the single-session shape above and totals are summed across them.</p>
 */
public final class JsonExporter
{
	private JsonExporter()
	{
	}

	/**
	 * @param gson RuneLite's injected Gson; a pretty-printing copy is derived from it
	 */
	public static String toJson(SessionRecord record, ZoneId zone, Gson gson)
	{
		return pretty(gson).toJson(session(record, zone));
	}

	/** Several sessions, oldest first, with totals summed across all of them. */
	public static String toJson(List<SessionRecord> records, ZoneId zone, Gson gson)
	{
		final List<SessionRecord> sorted = SessionSort.oldestFirst(records);
		long geGained = 0, geUsed = 0, haGained = 0, haUsed = 0, geCharge = 0, haCharge = 0, ms = 0, kills = 0;
		final JsonArray sessions = new JsonArray();
		for (SessionRecord rec : sorted)
		{
			final ProfitResult r = rec.getResult();
			geGained += r.getGeGained();
			geUsed += r.getGeUsed();
			haGained += r.getHaGained();
			haUsed += r.getHaUsed();
			geCharge += r.getGeChargeCost();
			haCharge += r.getHaChargeCost();
			ms += r.getDurationMillis();
			kills += KillTally.totalKills(rec.getKills());
			sessions.add(session(rec, zone));
		}

		final JsonObject totals = new JsonObject();
		totals.addProperty("durationSeconds", ms / 1000);
		totals.addProperty("duration", Formats.duration(ms));
		totals.addProperty("geGained", geGained);
		totals.addProperty("geUsed", geUsed);
		totals.addProperty("haGained", haGained);
		totals.addProperty("haUsed", haUsed);
		totals.addProperty("geChargeCost", geCharge);
		totals.addProperty("haChargeCost", haCharge);
		totals.addProperty("netGe", geGained - geUsed);
		totals.addProperty("netHa", haGained - haUsed);
		totals.addProperty("kills", kills);

		final JsonObject root = new JsonObject();
		root.addProperty("sessionCount", sorted.size());
		root.add("totals", totals);
		root.add("sessions", sessions);
		return pretty(gson).toJson(root);
	}

	private static Gson pretty(Gson gson)
	{
		return gson.newBuilder().setPrettyPrinting().serializeNulls().create();
	}

	private static JsonObject session(SessionRecord record, ZoneId zone)
	{
		final ProfitResult r = record.getResult();
		final JsonObject root = new JsonObject();
		root.addProperty("name", record.hasName() ? record.getName() : null);
		root.addProperty("account", record.getAccount());
		root.addProperty("start", Instant.ofEpochMilli(r.getStartTime()).atZone(zone).toOffsetDateTime().toString());
		root.addProperty("end", Instant.ofEpochMilli(r.getEndTime()).atZone(zone).toOffsetDateTime().toString());
		root.addProperty("durationSeconds", r.getDurationMillis() / 1000);
		root.addProperty("duration", Formats.duration(r.getDurationMillis()));

		final JsonObject totals = new JsonObject();
		totals.addProperty("geGained", r.getGeGained());
		totals.addProperty("geUsed", r.getGeUsed());
		totals.addProperty("haGained", r.getHaGained());
		totals.addProperty("haUsed", r.getHaUsed());
		totals.addProperty("geChargeCost", r.getGeChargeCost());
		totals.addProperty("haChargeCost", r.getHaChargeCost());
		totals.addProperty("netGe", r.getNetGe());
		totals.addProperty("netHa", r.getNetHa());
		totals.addProperty("netGePerHour", r.getNetGePerHour());
		totals.addProperty("kills", KillTally.totalKills(record.getKills()));
		root.add("totals", totals);

		root.add("gained", items(r.getGained()));
		root.add("used", items(r.getUsed()));

		final JsonArray charges = new JsonArray();
		for (ChargeUsage c : r.getCharges())
		{
			final JsonObject o = new JsonObject();
			o.addProperty("itemId", c.getItemId());
			o.addProperty("name", c.getName());
			o.addProperty("startCharges", c.getStartCharges() >= 0 ? c.getStartCharges() : null);
			o.addProperty("endCharges", c.getEndCharges() >= 0 ? c.getEndCharges() : null);
			o.addProperty("used", c.getUsed());
			o.addProperty("valued", c.isValued());
			o.addProperty("geTotal", c.getGeValue());
			o.addProperty("haTotal", c.getHaValue());
			o.addProperty("note", c.getNote());
			charges.add(o);
		}
		root.add("charges", charges);

		final JsonArray kills = new JsonArray();
		for (KillEntry k : record.getKills())
		{
			final JsonObject o = new JsonObject();
			o.addProperty("name", k.getName());
			o.addProperty("type", k.getType().name());
			o.addProperty("npcId", k.getNpcId() >= 0 ? k.getNpcId() : null);
			o.addProperty("combatLevel", k.getCombatLevel() > 0 ? k.getCombatLevel() : null);
			o.addProperty("count", k.getCount());
			o.addProperty("lootGe", k.getLootGe());
			o.addProperty("lootHa", k.getLootHa());
			kills.add(o);
		}
		root.add("kills", kills);
		return root;
	}

	private static JsonArray items(List<ItemDelta> rows)
	{
		final JsonArray arr = new JsonArray();
		for (ItemDelta d : rows)
		{
			final JsonObject o = new JsonObject();
			o.addProperty("itemId", d.getItemId());
			o.addProperty("name", d.getName());
			o.addProperty("quantity", d.getQuantity());
			o.addProperty("unit", d.getUnit());
			o.addProperty("geEach", each(d.getGeValue(), d.getQuantity()));
			o.addProperty("haEach", each(d.getHaValue(), d.getQuantity()));
			o.addProperty("geTotal", d.getGeValue());
			o.addProperty("haTotal", d.getHaValue());
			arr.add(o);
		}
		return arr;
	}

	/** Unit price; for dose/charge groups the average per dose/charge. */
	private static long each(long total, long qty)
	{
		return qty == 0 ? 0 : Math.round((double) total / qty);
	}
}
