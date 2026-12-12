RuneLite plugin that tracks what a trip actually cost you and what you made.

Press **Start Trip** before you leave, **End Trip** when you're back. It snapshots everything you're carrying at both points (inventory, gear, rune pouch, quiver, looting bag, charges) and shows a full breakdown of used items, gains, charge costs, and net profit at GE and High Alch prices.

---

## What gets counted

| Source | How it's read |
|---|---|
| Inventory | `InventoryID.INV` |
| Equipment | `InventoryID.WORN` |
| Rune pouch / Divine rune pouch | Varbits `RUNE_POUCH_TYPE_1..6` + `RUNE_POUCH_QUANTITY_1..6` → item id via enum `RUNEPOUCH_RUNE` (same as the Rune Pouch plugin). Only when a pouch is in the inventory. |
| Dizana's quiver | Varps `DIZANAS_QUIVER_TEMP_AMMO` / `_AMOUNT`, when the worn cape has param `QUIVER_AMMO_AVAILABLE` |
| Looting bag | Cached from `InventoryID.LOOTING_BAG` each time the game sends it (opening, checking or depositing into the bag). Remembered per account across restarts, and only counted while the bag is in your inventory. |
| Blowpipe darts & scales | Parsed from the blowpipe **Check** message, then treated as normal items |
| Weapon charges | Parsed from **Check** messages (`Your Trident of the swamp has 2,345 charges.`) |
| Jewellery charges | Read from RuneLite's built-in **Item Charges** plugin (dodgy, binding, forging, slaughter, expeditious, clay, chemistry, bounty, blood essence, …) |

Everything is merged by canonical item id. Equipping something or moving runes into the pouch does **not** count as used — only items that actually leave you do. Noted and un-noted versions of the same item are treated as identical.

---

## Tips for accurate numbers

- **Check charged weapons before Start and again before End.** Tridents, Sanguinesti, Tumeken's shadow, blowpipes, etc. have no varbit for charges. The last Check message is the only source. Anything you didn't re-check during the session is flagged in the results.
- Keep the built-in **Item Charges** plugin enabled if you care about jewellery charges.
- Potions and chargeable jewellery (`Prayer potion(4)` → `(3)`, `Ring of dueling(8)` → `(7)`, etc.) are grouped into one row counted in doses/charges by default. Turn off *Group doses & charges* if you want the raw item rows instead. Net value is the same either way.

---

## Charge pricing

Charges are valued from their material recipes at live GE/HA prices (see `charges/ChargeRecipes.java`).

Examples:
- Trident of the swamp → 5 fire + 1 chaos + 1 death + 1 Zulrah's scale per charge
- Sanguinesti staff → 2 blood runes per charge
- Tumeken's shadow → 2 soul + 5 chaos per charge

Items with no known recipe still report charge usage, just without a gp value.

---

## History

Finished sessions show up in the **History** tab, newest first.

- Click a session to reopen the full breakdown
- **Name / rename** a session with the *Name it* / *Rename* link above its breakdown (also on the Session tab after ending a trip), or *Rename...* in the right-click menu. Names show in the list and in every export (CSV, JSON, Discord, image, file names). Leave it empty to clear the name.
- Right-click to save, copy or delete it
- *Select* adds checkboxes; tick sessions (or *All*), then save or copy them together as **one CSV or JSON**. The CSV has a Sessions table (one row per session plus a Total) and an Items table where every row carries its session number. The JSON has summed `totals` plus a `sessions` array. Sessions are listed oldest first.
- *Clear all* wipes the list

History is stored **globally** (shared across accounts; each entry records the account name) under the RuneLite config group `tripprofit`, key `sessionHistory`. It survives client restarts and syncs with your RuneLite profile. *History size* (default 30, max 50, 0 = off) caps how many are kept. Prices are frozen when a session ends, so old sessions don't change when the market moves.

---

## Export

Every finished session (the one you just ended, or any session in History) has two button rows. In History, the same options are on the right-click menu.

| | CSV | JSON | Image | Discord |
|---|---|---|---|---|
| **Save to file** | ✓ | ✓ | ✓ (PNG) | |
| **Copy to clipboard** | ✓ | ✓ | ✓ | ✓ |

- **CSV**: metadata, one row per changed item (`Type, Item, Quantity Change, Unit, GE Price, HA Price, Total GE, Total HA`), then totals. Used items and charges are negative, so `SUM(Total GE)` equals net profit. Copying it lets you paste straight into Excel or Google Sheets.
- **JSON**: account, ISO-8601 start/end, duration, totals, and `gained` / `used` / `charges` arrays with per-item prices. Handy for scripts or your own tools.
- **Image**: a dark summary card (net profit, GP/hr, totals, top gained/used with icons), ready to paste or share.
- **Discord**: a compact message; totals and the top 5 gained/used go in ` ```diff ` blocks (green `+` / red `-`). Always under Discord's 2,000-character limit.

Files are saved through RuneLite's file chooser, only where you pick.

---

## Kills

Each trip lists what you killed, one row per kind of monster (e.g. *Vorkath x7*, *Zombified Spawn x2*), with a small picture drawn from the monster's own model and the value of what it dropped. The summary adds **Kills** and **GE profit / kill**.

- NPC kills come from the game's own loot tracker (relayed by RuneLite), so the server decides whose kill it was. Damaging something another player kills doesn't count. A kill that drops nothing isn't counted (rare).
- With RuneLite's **Loot Tracker** plugin on, Barrows, raids, the Gauntlet, clue caskets and pickpockets are listed too.
- Kills are saved with the session and included in CSV, JSON and Discord exports. Turn it off with **Track kills**.

---

## Live tracking & overlay

While a trip is running, the plugin re-checks what you're carrying every few seconds (**Live update interval**, default 3 s). The Session tab then shows the live breakdown of what you've used and gained so far. End Trip still does one final, fresh calculation.

The on-screen overlay has three settings in the **Overlay** section:

- **Overlay**: show the overlay at all
- **Status**: "Trip Started" in green or "Trip Not Started" in red, so you don't forget to press Start
- **Session**: the running trip's net gain/loss in GP (GE prices)

Hold **ALT** and drag the overlay to move it (ALT + right-click resets its position).

---

## Config highlights

- **Price source** — RuneLite setting / GE guide / Wiki real-time
- **Track item charges** — on/off for weapons + jewellery
- **Live update interval** — how often the running trip is recalculated (1–60 s)
- **Include looting bag** — uses the bag's contents from the last time you opened, checked or deposited into it
- **Ignored items** — comma-separated names, supports `*` wildcards (default: `Vial`)
- **Group doses & charges**
- **Show High Alch values**
- **History size**
- **Confirm restart** — ask before discarding a running session when you hit Start again

---

## Dev

```bash
./gradlew run
```

Launches a dev RuneLite client with only this plugin loaded.

`ImagePreview` (in test sources) renders the share card for a sample session without needing a client. Also wired into `../dev-launcher`.
