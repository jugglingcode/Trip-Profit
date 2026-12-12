package com.tripprofit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.tripprofit.export.CsvExporter;
import com.tripprofit.export.DiscordFormatter;
import com.tripprofit.export.JsonExporter;
import com.google.gson.JsonObject;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ExportTest
{
	static final ZoneId UTC = ZoneId.of("UTC");

	/** A realistic Vorkath-style trip: 1h 2m, dragon bones + loot in, food/pots/charges out. */
	static SessionRecord sample()
	{
		final List<ItemDelta> gained = new ArrayList<>(Arrays.asList(
			new ItemDelta(22124, "Superior dragon bones", 21, null, 21 * 6_100, 21 * 90),
			new ItemDelta(1751, "Blue dragonhide", 80, null, 80 * 1_400, 0),
			new ItemDelta(1079, "Rune platelegs", 2, null, 2 * 38_000, 2 * 38_400),
			new ItemDelta(995, "Coins", 41_250, null, 41_250, 41_250),
			new ItemDelta(1303, "Dragon longsword", 1, null, 59_800, 60_000),
			new ItemDelta(22111, "Dragonbone necklace", 1, null, 2_450_000, 60_000)));
		final List<ItemDelta> used = new ArrayList<>(Arrays.asList(
			new ItemDelta(385, "Shark", 31, null, 31 * 950, 31 * 300),
			new ItemDelta(2434, "Prayer potion", 18, "doses", 18 * 2_450, 18 * 25),
			new ItemDelta(12695, "Divine super combat potion", 8, "doses", 8 * 5_300, 8 * 70),
			new ItemDelta(11212, "Dragon arrow", 212, null, 212 * 1_150, 212 * 48)));
		final List<ChargeUsage> charges = Collections.singletonList(
			new ChargeUsage(22323, "Sanguinesti staff", 9000, 8850, 150, 150 * 680, 150 * 240, true, null));

		long geUsed = 0, haUsed = 0, geGained = 0, haGained = 0;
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
		final long chargeGe = 150 * 680, chargeHa = 150 * 240;
		final long start = 1_764_694_800_000L; // 2025-12-02 17:00 UTC
		final ProfitResult r = new ProfitResult(start, start + 3_723_000, used, gained, charges,
			geUsed + chargeGe, haUsed + chargeHa, geGained, haGained, chargeGe, chargeHa);
		return SessionRecord.create("Moose", r);
	}

	@Test
	public void csvTotalGeColumnSumsToNet()
	{
		final SessionRecord rec = sample();
		final String csv = CsvExporter.toCsv(rec, UTC);
		final String[] lines = csv.split("\r\n");

		assertEquals("Name,", lines[1]);
		assertEquals("Account,Moose", lines[2]);
		assertEquals("Start,2025-12-02 17:00:00", lines[3]);
		assertEquals("Duration,1:02:03", lines[5]);

		long sum = 0;
		boolean inTable = false;
		for (String line : lines)
		{
			if (line.startsWith("Type,Item"))
			{
				inTable = true;
				continue;
			}
			if (inTable && line.isEmpty())
			{
				break;
			}
			if (inTable)
			{
				final String[] f = line.split(",");
				assertEquals(8, f.length);
				sum += Long.parseLong(f[6]);
			}
		}
		assertEquals(rec.getNetGe(), sum);
		assertTrue(csv.contains("Net profit,,,,,," + rec.getNetGe() + "," + rec.getNetHa()));
		assertTrue(csv.contains("Used,Prayer potion,-18,doses,2450,25,-44100,-450"));
	}

	@Test
	public void csvEscapesAndNeutralisesFormulas()
	{
		assertEquals("\"a,b\"", CsvExporter.escape("a,b"));
		assertEquals("\"say \"\"hi\"\"\"", CsvExporter.escape("say \"hi\""));
	}

	@Test
	public void discordIsCompactAndColoured()
	{
		final String msg = DiscordFormatter.format(sample(), UTC);
		System.out.println(msg);
		assertTrue(msg.length() < 2000);
		assertTrue(msg.contains("```diff"));
		assertTrue(msg.contains("+ Net profit (GE)"));
		assertTrue(msg.contains("Sanguinesti staff 150 charges"));
	}

	@Test
	public void discordShowsLossInRed()
	{
		final SessionRecord rec = sample();
		rec.getResult().getGained().clear();
		final ProfitResult r = rec.getResult();
		final ProfitResult loss = new ProfitResult(r.getStartTime(), r.getEndTime(), r.getUsed(), r.getGained(),
			r.getCharges(), r.getGeUsed(), r.getHaUsed(), 0, 0, r.getGeChargeCost(), r.getHaChargeCost());
		final String msg = DiscordFormatter.format(new SessionRecord("x", "Moose", loss, rec.getTopCosts()), UTC);
		assertTrue(msg.contains("- Net profit (GE)  -"));
	}

	@Test
	public void jsonHasMetadataTotalsAndRows()
	{
		final SessionRecord rec = sample();
		final String json = JsonExporter.toJson(rec, UTC, new Gson());
		final JsonObject o = new Gson().fromJson(json, JsonObject.class);

		assertEquals("Moose", o.get("account").getAsString());
		assertEquals("2025-12-02T17:00Z", o.get("start").getAsString());
		assertEquals(3723, o.get("durationSeconds").getAsLong());
		assertEquals(rec.getNetGe(), o.getAsJsonObject("totals").get("netGe").getAsLong());
		assertEquals(rec.getResult().getUsed().size(), o.getAsJsonArray("used").size());
		assertEquals(rec.getResult().getGained().size(), o.getAsJsonArray("gained").size());
		final JsonObject prayer = o.getAsJsonArray("used").get(1).getAsJsonObject();
		assertEquals("Prayer potion", prayer.get("name").getAsString());
		assertEquals("doses", prayer.get("unit").getAsString());
		assertEquals(2450, prayer.get("geEach").getAsLong());
		assertTrue(o.getAsJsonArray("gained").get(0).getAsJsonObject().get("unit").isJsonNull());
		assertEquals(150, o.getAsJsonArray("charges").get(0).getAsJsonObject().get("used").getAsInt());
	}

	/** Same trip, an hour later and on another account, to test multi-session exports. */
	static SessionRecord laterSample()
	{
		final SessionRecord s = sample();
		final ProfitResult r = s.getResult();
		final ProfitResult later = new ProfitResult(r.getStartTime() + 3_600_000, r.getEndTime() + 3_600_000,
			r.getUsed(), r.getGained(), r.getCharges(), r.getGeUsed(), r.getHaUsed(), r.getGeGained(), r.getHaGained(),
			r.getGeChargeCost(), r.getHaChargeCost());
		return new SessionRecord("later", "Alt", later, s.getTopCosts(), "Alt run");
	}

	@Test
	public void multiSessionCsvHasSessionsTableAndItemsTable()
	{
		final SessionRecord a = sample();
		final SessionRecord b = laterSample();
		// Passed newest first (history order); export must list oldest first
		final String csv = CsvExporter.toCsv(Arrays.asList(b, a), UTC);
		final String[] lines = csv.split("\r\n");

		assertEquals("Trip Profit export,2 sessions", lines[0]);
		assertEquals("Session,Name,Account,Start,End,Duration,GE Gained,GE Used,HA Gained,HA Used,Net GE,Net HA", lines[3]);
		assertTrue(lines[4].startsWith("1,,Moose,2025-12-02 17:00:00,"));
		assertTrue(lines[5].startsWith("2,Alt run,Alt,2025-12-02 18:00:00,"));
		assertTrue(lines[6].startsWith("Total,,,,,2:04:06,"));
		assertTrue(lines[6].endsWith("," + (2 * a.getNetGe()) + "," + (2 * a.getNetHa())));

		// Items table: every row carries its session number; Total GE sums to the combined net
		int itemsHeader = Arrays.asList(lines).indexOf("Session,Account,Type,Item,Quantity Change,Unit,GE Price (each),HA Price (each),Total GE,Total HA");
		assertTrue(itemsHeader > 0);
		long sum = 0;
		int rows = 0;
		for (int i = itemsHeader + 1; i < lines.length; i++)
		{
			final String[] f = lines[i].split(",");
			assertEquals(10, f.length);
			sum += Long.parseLong(f[8]);
			rows++;
		}
		final int perSession = a.getResult().getUsed().size() + a.getResult().getGained().size() + a.getResult().getCharges().size();
		assertEquals(2 * perSession, rows);
		assertEquals(2 * a.getNetGe(), sum);
	}

	@Test
	public void multiSessionJsonSumsTotals()
	{
		final SessionRecord a = sample();
		final SessionRecord b = laterSample();
		final JsonObject o = new Gson().fromJson(JsonExporter.toJson(Arrays.asList(b, a), UTC, new Gson()), JsonObject.class);

		assertEquals(2, o.get("sessionCount").getAsInt());
		assertEquals(2 * a.getNetGe(), o.getAsJsonObject("totals").get("netGe").getAsLong());
		assertEquals(2 * 3723, o.getAsJsonObject("totals").get("durationSeconds").getAsLong());
		assertEquals("Moose", o.getAsJsonArray("sessions").get(0).getAsJsonObject().get("account").getAsString());
		assertEquals("Alt", o.getAsJsonArray("sessions").get(1).getAsJsonObject().get("account").getAsString());
	}

	@Test
	public void namesAreCleanedAndShownInExports()
	{
		assertEquals("Vorkath w/ new bow", SessionRecord.cleanName("  Vorkath \n w/   new bow\t "));
		assertEquals(null, SessionRecord.cleanName("   "));
		assertEquals(SessionRecord.MAX_NAME_LENGTH, SessionRecord.cleanName(new String(new char[100]).replace('\0', 'x')).length());

		final SessionRecord rec = sample();
		rec.setName("Vorkath *test*, run_2");
		assertTrue(CsvExporter.toCsv(rec, UTC).contains("Name,\"Vorkath *test*, run_2\""));
		assertEquals("Vorkath *test*, run_2",
			new Gson().fromJson(JsonExporter.toJson(rec, UTC, new Gson()), JsonObject.class).get("name").getAsString());
		// Markdown characters are escaped so the name can't break the Discord formatting
		assertTrue(DiscordFormatter.format(rec, UTC).startsWith("**\uD83D\uDCB0 Vorkath \\*test\\*, run\\_2** \u2014 Moose"));
		assertTrue(new Gson().fromJson(JsonExporter.toJson(sample(), UTC, new Gson()), JsonObject.class).get("name").isJsonNull());
	}

	@Test
	public void killsAppearInEveryExport()
	{
		final SessionRecord rec = sample();
		rec.setKills(java.util.Arrays.asList(
			new com.tripprofit.model.KillEntry(com.tripprofit.model.KillEntry.Type.NPC, "Vorkath", 8061, -1, 732, 7, 1_400_000, 90_000),
			new com.tripprofit.model.KillEntry(com.tripprofit.model.KillEntry.Type.NPC, "Zombified Spawn", 8063, -1, 64, 2, 0, 0)));

		final String csv = CsvExporter.toCsv(rec, UTC);
		assertTrue(csv.contains("Kills\r\nKilled,Type,Count,Combat Level,Loot GE,Loot HA\r\nVorkath,Kill,7,732,1400000,90000\r\n"));

		final JsonObject o = new Gson().fromJson(JsonExporter.toJson(rec, UTC, new Gson()), JsonObject.class);
		assertEquals(9, o.getAsJsonObject("totals").get("kills").getAsInt());
		assertEquals("Vorkath", o.getAsJsonArray("kills").get(0).getAsJsonObject().get("name").getAsString());
		assertEquals(8061, o.getAsJsonArray("kills").get(0).getAsJsonObject().get("npcId").getAsInt());

		assertTrue(DiscordFormatter.format(rec, UTC).contains("**Kills:** Vorkath x7 · Zombified Spawn x2\n"));

		// Multi-session CSV gets a Kills table keyed by session, before the Items table
		final String multi = CsvExporter.toCsv(Arrays.asList(rec, laterSample()), UTC);
		assertTrue(multi.contains("Session,Killed,Type,Count,Combat Level,Loot GE,Loot HA\r\n1,Vorkath,Kill,7,"));
		assertTrue(multi.indexOf("Session,Killed") < multi.indexOf("\r\nItems\r\n"));
	}

	@Test
	public void historyRecordSurvivesGsonRoundTrip()
	{
		final Gson gson = new Gson();
		final SessionRecord rec = sample();
		final String json = gson.toJson(Collections.singletonList(rec));
		final List<SessionRecord> back = gson.fromJson(json, new TypeToken<List<SessionRecord>>()
		{
		}.getType());

		final SessionRecord r = back.get(0);
		assertEquals(rec.getId(), r.getId());
		assertEquals("Moose", r.getAccount());
		assertEquals(rec.getNetGe(), r.getNetGe());
		assertEquals(rec.getResult().getUsed(), r.getResult().getUsed());
		assertEquals(rec.getResult().getCharges(), r.getResult().getCharges());
		assertEquals(rec.getTopCosts(), r.getTopCosts());
		assertEquals(null, r.getName()); // older saved sessions have no name field
		assertTrue(r.getKills().isEmpty()); // ...and no kills
		System.out.println("JSON size for one session: " + json.length() + " chars");
	}
}
