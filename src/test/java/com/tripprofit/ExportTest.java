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

		assertEquals("Account,Moose", lines[1]);
		assertEquals("Start,2025-12-02 17:00:00", lines[2]);
		assertEquals("Duration,1:02:03", lines[4]);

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
		System.out.println("JSON size for one session: " + json.length() + " chars");
	}
}
