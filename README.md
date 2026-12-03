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
| Looting bag | `InventoryID.LOOTING_BAG` (only after you've opened/checked it this login) |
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
- Right-click for export or delete
- *Clear all* wipes the list

History is stored **globally** (shared across accounts; each entry records the account name) under the RuneLite config group `tripprofit`, key `sessionHistory`. It survives client restarts and syncs with your RuneLite profile. *History size* (default 30, max 50, 0 = off) caps how many are kept. Prices are frozen when a session ends, so old sessions don't change when the market moves.

---

## Export

Every result (live or from history) has a **CSV / Discord / Image** button row:

| Button | What it does |
|---|---|
| **CSV** | Saves a spreadsheet. Metadata, one row per changed item (`Type, Item, Quantity Change, Unit, GE Price, HA Price, Total GE, Total HA`), then totals. Used items and charges are negative, so `SUM(Total GE)` equals net profit. |
| **Discord** | Copies a compact message. Totals + top 5 gained/used go in ` ```diff ` blocks (green `+` / red `-`). Always under Discord's 2,000 character limit. |
| **Image** | Copies a dark summary card (net profit, GP/hr, totals, top gained/used with icons) to the clipboard, ready to paste. |

---

## Config highlights

- **Price source** — RuneLite setting / GE guide / Wiki real-time
- **Track item charges** — on/off for weapons + jewellery
- **Include looting bag**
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
