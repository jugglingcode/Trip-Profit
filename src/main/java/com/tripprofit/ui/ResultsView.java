package com.tripprofit.ui;

import com.tripprofit.Formats;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.export.ExportAction;
import com.tripprofit.model.ChargeUsage;
import com.tripprofit.kills.KillTally;
import com.tripprofit.kills.NpcIconService;
import com.tripprofit.model.ItemDelta;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.AsyncBufferedImage;

/**
 * The detailed breakdown of one session: summary card, export button row, and collapsible
 * Used / Gained / Charges lists. Used both for the session that just ended and for sessions
 * re-opened from history, so the two always look identical. EDT only.
 */
class ResultsView extends JPanel
{
	static final Color MUTED = ColorScheme.LIGHT_GRAY_COLOR.darker();

	/** What the export buttons do; implemented by the panel. */
	interface Actions
	{
		void export(SessionRecord record, ExportAction action);

		/** Ask for a new name for this session (empty clears it). */
		void rename(SessionRecord record);
	}

	private final ItemManager itemManager;
	private final NpcIconService npcIcons;
	private final TripProfitConfig config;
	private final Actions actions;

	private SessionRecord record;
	/** Live view of the running session: no export row, no duration (the status bar has it). */
	private boolean live;

	// Collapsed state survives re-renders
	private boolean usedCollapsed;
	private boolean gainedCollapsed;
	private boolean chargesCollapsed;
	private boolean killsCollapsed;

	ResultsView(ItemManager itemManager, NpcIconService npcIcons, TripProfitConfig config, Actions actions)
	{
		super(new GridBagLayout());
		this.itemManager = itemManager;
		this.npcIcons = npcIcons;
		this.config = config;
		this.actions = actions;
		setOpaque(false);
	}

	void setRecord(SessionRecord record)
	{
		this.record = record;
		this.live = false;
		render();
	}

	/**
	 * Show an in-progress result. Called every few seconds, so it only rebuilds the view when
	 * something actually changed; otherwise rows would flicker and tooltips would vanish.
	 */
	void setLive(ProfitResult result, List<KillEntry> kills)
	{
		if (live && record != null && sameContent(record.getResult(), result) && record.getKills().equals(kills))
		{
			return;
		}
		this.record = new SessionRecord("live", "", result, Collections.emptyList(), null, kills);
		this.live = true;
		render();
	}

	boolean isLive()
	{
		return live;
	}

	/** Same rows and totals, ignoring the timestamps (which change on every update). */
	private static boolean sameContent(ProfitResult a, ProfitResult b)
	{
		return a.getUsed().equals(b.getUsed())
			&& a.getGained().equals(b.getGained())
			&& a.getCharges().equals(b.getCharges())
			&& a.getGeUsed() == b.getGeUsed()
			&& a.getHaUsed() == b.getHaUsed()
			&& a.getGeGained() == b.getGeGained()
			&& a.getHaGained() == b.getHaGained();
	}

	SessionRecord getRecord()
	{
		return record;
	}

	void render()
	{
		removeAll();
		if (record != null)
		{
			final ProfitResult r = record.getResult();
			final GridBagConstraints c = column();
			if (!live)
			{
				add(buildNameRow(), c);
				c.gridy++;
				c.insets = new Insets(4, 0, 0, 0);
			}
			add(buildSummary(r), c);
			c.gridy++;
			c.insets = new Insets(0, 0, 0, 0);

			if (!live)
			{
				c.insets = new Insets(4, 0, 0, 0);
				add(buildExportRow(), c);
				c.gridy++;
			}

			c.insets = new Insets(8, 0, 0, 0);
			if (!record.getKills().isEmpty())
			{
				add(buildKillSection(record.getKills()), c);
				c.gridy++;
			}
			add(buildItemSection("Used", r.getUsed(), true, usedCollapsed, v -> usedCollapsed = v), c);
			c.gridy++;
			add(buildItemSection("Gained", r.getGained(), false, gainedCollapsed, v -> gainedCollapsed = v), c);
			c.gridy++;
			if (!r.getCharges().isEmpty())
			{
				add(buildChargeSection(r.getCharges()), c);
			}
		}
		revalidate();
		repaint();
	}

	// ------------------------------------------------------------------ name

	/** The session's name (or "Unnamed session") with a Rename link. */
	private JPanel buildNameRow()
	{
		final JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		final JLabel name = new JLabel(record.hasName() ? record.getName() : "Unnamed session");
		name.setFont(record.hasName() ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeSmallFont());
		name.setForeground(record.hasName() ? Color.WHITE : MUTED);
		name.setToolTipText(record.hasName() ? record.getName() : null);
		row.add(name, BorderLayout.CENTER);
		row.add(HistoryPanel.link(record.hasName() ? "Rename" : "Name it", Formats.GOLD, () -> actions.rename(record)),
			BorderLayout.EAST);
		return row;
	}

	// ------------------------------------------------------------------ export row

	/** Two labelled button rows: "Save to file" (CSV, JSON, Image) and "Copy to clipboard" (+ Discord). */
	private JPanel buildExportRow()
	{
		final JPanel p = new JPanel(new GridBagLayout());
		p.setOpaque(false);
		final GridBagConstraints c = column();
		p.add(exportGroup("Save to file", true), c);
		c.gridy++;
		c.insets = new Insets(4, 0, 0, 0);
		p.add(exportGroup("Copy to clipboard", false), c);
		return p;
	}

	private JPanel exportGroup(String title, boolean save)
	{
		final JPanel group = new JPanel(new BorderLayout(0, 2));
		group.setOpaque(false);
		final JLabel label = new JLabel(title);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(MUTED);
		group.add(label, BorderLayout.NORTH);

		final JPanel buttons = new JPanel(new GridLayout(1, 0, 4, 0));
		buttons.setOpaque(false);
		for (ExportAction action : ExportAction.values())
		{
			if (action.isSave() == save)
			{
				buttons.add(smallButton(action.getShortLabel(), action.getTooltip(), () -> actions.export(record, action)));
			}
		}
		group.add(buttons, BorderLayout.CENTER);
		return group;
	}

	static JButton smallButton(String text, String tooltip, Runnable onClick)
	{
		final JButton b = new JButton(text);
		b.setFont(FontManager.getRunescapeSmallFont());
		b.setFocusPainted(false);
		b.setToolTipText(tooltip);
		b.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		b.setBorder(new EmptyBorder(5, 4, 5, 4));
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		b.addActionListener(e -> onClick.run());
		b.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseEntered(MouseEvent e)
			{
				b.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				b.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		});
		return b;
	}

	// ------------------------------------------------------------------ summary

	private JPanel buildSummary(ProfitResult r)
	{
		final JPanel p = new JPanel(new GridBagLayout());
		p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		p.setBorder(new EmptyBorder(8, 8, 8, 8));
		final GridBagConstraints c = column();

		final JLabel netLabel = new JLabel(live ? "Net so far (GE) · live" : "Net profit (GE)");
		netLabel.setFont(FontManager.getRunescapeSmallFont());
		netLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		p.add(netLabel, c);
		c.gridy++;

		final JLabel net = new JLabel(Formats.signedGp(r.getNetGe()));
		net.setFont(FontManager.getRunescapeBoldFont().deriveFont(20f));
		net.setForeground(Formats.colorFor(r.getNetGe()));
		net.setToolTipText(Formats.exact(r.getNetGe()) + " gp");
		p.add(net, c);
		c.gridy++;

		c.insets = new Insets(6, 0, 0, 0);
		p.add(summaryLine("Net profit (HA)", r.getNetHa(), true), c);
		c.gridy++;
		final int kills = KillTally.totalKills(record.getKills());
		if (kills > 0)
		{
			c.insets = new Insets(2, 0, 0, 0);
			p.add(textLine("Kills", Formats.exact(kills)), c);
			c.gridy++;
			p.add(summaryLine("GE profit / kill", r.getNetGe() / kills, true), c);
			c.gridy++;
		}
		c.insets = new Insets(2, 0, 0, 0);
		if (!live)
		{
			if (r.getNetGePerHour() != 0)
			{
				p.add(summaryLine("GE profit / hour", r.getNetGePerHour(), true), c);
				c.gridy++;
			}
			p.add(textLine("Duration", Formats.duration(r.getDurationMillis())), c);
			c.gridy++;
		}

		c.insets = new Insets(8, 0, 0, 0);
		p.add(separator(), c);
		c.gridy++;
		c.insets = new Insets(4, 0, 0, 0);
		p.add(summaryLine("Total GE gained", r.getGeGained(), false), c);
		c.gridy++;
		c.insets = new Insets(2, 0, 0, 0);
		p.add(summaryLine("Total GE used", r.getGeUsed(), false), c);
		c.gridy++;
		if (r.getGeChargeCost() != 0)
		{
			p.add(textLine("  incl. charges", Formats.gp(r.getGeChargeCost())), c);
			c.gridy++;
		}
		p.add(summaryLine("Total HA gained", r.getHaGained(), false), c);
		c.gridy++;
		p.add(summaryLine("Total HA used", r.getHaUsed(), false), c);
		return p;
	}

	// ------------------------------------------------------------------ sections

	private interface Toggle
	{
		void set(boolean collapsed);
	}

	private JPanel buildItemSection(String title, List<ItemDelta> rows, boolean used, boolean collapsed, Toggle toggle)
	{
		final long total = rows.stream().mapToLong(ItemDelta::getGeValue).sum();
		final JPanel body = new JPanel(new GridBagLayout());
		body.setOpaque(false);
		final GridBagConstraints c = column();
		c.insets = new Insets(2, 0, 0, 0);
		if (rows.isEmpty())
		{
			final JLabel none = new JLabel("Nothing");
			none.setFont(FontManager.getRunescapeSmallFont());
			none.setForeground(MUTED);
			none.setBorder(new EmptyBorder(4, 4, 4, 4));
			body.add(none, c);
		}
		for (ItemDelta d : rows)
		{
			body.add(itemRow(d, used), c);
			c.gridy++;
		}
		return section(title + " (" + rows.size() + ")", (used ? "-" : "+") + Formats.gp(total),
			used ? Formats.LOSS : Formats.PROFIT, body, collapsed, toggle);
	}

	private JPanel buildKillSection(List<KillEntry> rows)
	{
		final long loot = rows.stream().mapToLong(KillEntry::getLootGe).sum();
		final int kills = KillTally.totalKills(rows);
		final JPanel body = new JPanel(new GridBagLayout());
		body.setOpaque(false);
		final GridBagConstraints c = column();
		c.insets = new Insets(2, 0, 0, 0);
		for (KillEntry k : rows)
		{
			body.add(killRow(k), c);
			c.gridy++;
		}
		final String title = kills > 0 ? "Kills (" + kills + ")" : "Loot sources (" + rows.size() + ")";
		final JPanel section = section(title, Formats.gp(loot) + " dropped", Formats.GOLD, body, killsCollapsed,
			v -> killsCollapsed = v);
		section.setToolTipText("What dropped, for information. Profit above comes from what you carried at Start and End.");
		return section;
	}

	private JPanel killRow(KillEntry k)
	{
		final JPanel row = rowPanel();

		final JLabel icon = iconLabel();
		if (k.getNpcId() >= 0)
		{
			npcIcons.getIcon(k.getNpcId()).addTo(icon); // drawn from the monster's own model
		}
		else if (k.getIconItemId() > 0)
		{
			itemManager.getImage(k.getIconItemId()).addTo(icon); // events: their best drop
		}
		row.add(icon, BorderLayout.WEST);

		final String what;
		switch (k.getType())
		{
			case EVENT:
				what = "x" + Formats.exact(k.getCount()) + (k.getCount() == 1 ? " completion" : " completions");
				break;
			case PICKPOCKET:
				what = "x" + Formats.exact(k.getCount()) + " pickpocketed";
				break;
			case NPC:
			default:
				what = "x" + Formats.exact(k.getCount()) + (k.getCombatLevel() > 0 ? "  (lvl " + k.getCombatLevel() + ")" : "");
				break;
		}
		row.add(twoLines(k.getName(), Color.WHITE, what, Formats.GOLD), BorderLayout.CENTER);
		row.add(valueColumn(k.getLootGe(), k.getLootHa()), BorderLayout.EAST);

		row.setToolTipText("<html><b>" + k.getName() + "</b><br>" + what.trim()
			+ "<br>Dropped: " + Formats.exact(k.getLootGe()) + " gp GE / " + Formats.exact(k.getLootHa()) + " gp HA"
			+ (k.getCount() > 1 ? "<br>Per kill: " + Formats.exact(k.getLootGe() / k.getCount()) + " gp GE" : "")
			+ "</html>");
		return row;
	}

	private JPanel buildChargeSection(List<ChargeUsage> rows)
	{
		final long total = rows.stream().mapToLong(ChargeUsage::getGeValue).sum();
		final JPanel body = new JPanel(new GridBagLayout());
		body.setOpaque(false);
		final GridBagConstraints c = column();
		c.insets = new Insets(2, 0, 0, 0);
		for (ChargeUsage u : rows)
		{
			body.add(chargeRow(u), c);
			c.gridy++;
		}
		return section("Charges (" + rows.size() + ")", total == 0 ? "" : "-" + Formats.gp(total), Formats.LOSS,
			body, chargesCollapsed, v -> chargesCollapsed = v);
	}

	private JPanel section(String title, String value, Color valueColor, JPanel body, boolean collapsed, Toggle toggle)
	{
		final JPanel wrap = new JPanel(new BorderLayout());
		wrap.setOpaque(false);

		final JPanel header = new JPanel(new BorderLayout());
		header.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
		header.setBorder(new EmptyBorder(5, 6, 5, 6));
		header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		final JLabel name = new JLabel((collapsed ? "▶ " : "▼ ") + title);
		name.setFont(FontManager.getRunescapeBoldFont());
		name.setForeground(Color.WHITE);
		final JLabel val = new JLabel(value);
		val.setFont(FontManager.getRunescapeSmallFont());
		val.setForeground(valueColor);
		header.add(name, BorderLayout.WEST);
		header.add(val, BorderLayout.EAST);
		header.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				toggle.set(!collapsed);
				render();
			}
		});

		wrap.add(header, BorderLayout.NORTH);
		if (!collapsed)
		{
			wrap.add(body, BorderLayout.CENTER);
		}
		return wrap;
	}

	private JPanel itemRow(ItemDelta d, boolean used)
	{
		final JPanel row = rowPanel();

		final JLabel icon = iconLabel();
		final boolean grouped = d.getUnit() != null;
		final boolean stack = !grouped && d.getQuantity() > 1;
		final AsyncBufferedImage img = itemManager.getImage(d.getItemId(),
			(int) Math.min(Integer.MAX_VALUE, grouped ? 1 : d.getQuantity()), stack);
		img.addTo(icon);
		row.add(icon, BorderLayout.WEST);

		final String qty = (used ? "-" : "+") + Formats.exact(d.getQuantity()) + (grouped ? " " + d.getUnit() : "");
		row.add(twoLines(d.getName(), Color.WHITE, qty, used ? Formats.LOSS : Formats.PROFIT), BorderLayout.CENTER);
		row.add(valueColumn(d.getGeValue(), d.getHaValue()), BorderLayout.EAST);

		row.setToolTipText("<html><b>" + d.getName() + "</b><br>"
			+ (used ? "Used: " : "Gained: ") + Formats.exact(d.getQuantity()) + (grouped ? " " + d.getUnit() : "") + "<br>"
			+ "GE: " + Formats.exact(d.getGeValue()) + " gp"
			+ (!grouped && d.getQuantity() > 0 ? " (" + Formats.exact(d.getGeValue() / d.getQuantity()) + " ea)" : "")
			+ "<br>HA: " + Formats.exact(d.getHaValue()) + " gp</html>");
		return row;
	}

	private JPanel chargeRow(ChargeUsage u)
	{
		final JPanel row = rowPanel();

		final JLabel icon = iconLabel();
		itemManager.getImage(u.getItemId()).addTo(icon);
		row.add(icon, BorderLayout.WEST);

		final String detail;
		final Color detailColor;
		if (u.getStartCharges() < 0 || u.getEndCharges() < 0)
		{
			detail = "unknown";
			detailColor = MUTED;
		}
		else
		{
			detail = (u.getUsed() >= 0 ? "-" : "+") + Formats.exact(Math.abs(u.getUsed()))
				+ " (" + Formats.exact(u.getEndCharges()) + " left)";
			detailColor = u.getUsed() >= 0 ? Formats.LOSS : Formats.PROFIT;
		}
		row.add(twoLines(u.getName(), Color.WHITE, detail, detailColor), BorderLayout.CENTER);
		if (u.isValued())
		{
			row.add(valueColumn(u.getGeValue(), u.getHaValue()), BorderLayout.EAST);
		}

		final StringBuilder tip = new StringBuilder("<html><b>").append(u.getName()).append("</b>");
		if (u.getStartCharges() >= 0 && u.getEndCharges() >= 0)
		{
			tip.append("<br>Start: ").append(Formats.exact(u.getStartCharges()))
				.append("<br>End: ").append(Formats.exact(u.getEndCharges()));
		}
		if (u.isValued())
		{
			tip.append("<br>GE: ").append(Formats.exact(u.getGeValue())).append(" gp")
				.append("<br>HA: ").append(Formats.exact(u.getHaValue())).append(" gp");
		}
		if (u.getNote() != null)
		{
			tip.append("<br><i>").append(u.getNote()).append("</i>");
		}
		row.setToolTipText(tip.append("</html>").toString());

		if (u.getNote() != null)
		{
			final JPanel withNote = new JPanel(new BorderLayout());
			withNote.setOpaque(false);
			withNote.add(row, BorderLayout.CENTER);
			final JLabel note = new JLabel("<html>" + u.getNote() + "</html>");
			note.setFont(FontManager.getRunescapeSmallFont());
			note.setForeground(Formats.GOLD.darker());
			note.setBorder(new EmptyBorder(2, 6, 4, 6));
			note.setOpaque(true);
			note.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			withNote.add(note, BorderLayout.SOUTH);
			return withNote;
		}
		return row;
	}

	// ------------------------------------------------------------------ small builders

	static GridBagConstraints column()
	{
		final GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0;
		c.gridy = 0;
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		c.anchor = GridBagConstraints.NORTH;
		return c;
	}

	private static JPanel rowPanel()
	{
		final JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		row.setBorder(new EmptyBorder(3, 4, 3, 6));
		return row;
	}

	private static JLabel iconLabel()
	{
		final JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(36, 32));
		icon.setHorizontalAlignment(SwingConstants.CENTER);
		return icon;
	}

	static JPanel twoLines(String top, Color topColor, String bottom, Color bottomColor)
	{
		final JPanel p = new JPanel(new GridLayout(2, 1));
		p.setOpaque(false);
		final JLabel a = new JLabel(top);
		a.setFont(FontManager.getRunescapeSmallFont());
		a.setForeground(topColor);
		final JLabel b = new JLabel(bottom);
		b.setFont(FontManager.getRunescapeSmallFont());
		b.setForeground(bottomColor);
		p.add(a);
		p.add(b);
		// Let the name column shrink so long names truncate with "..." instead of pushing values off-panel
		p.setMinimumSize(new Dimension(0, 0));
		p.setPreferredSize(new Dimension(10, 30));
		return p;
	}

	private JPanel valueColumn(long ge, long ha)
	{
		final JPanel p = new JPanel(new GridLayout(2, 1));
		p.setOpaque(false);
		final JLabel geLabel = new JLabel(Formats.gp(ge) + " GE", SwingConstants.RIGHT);
		geLabel.setFont(FontManager.getRunescapeSmallFont());
		geLabel.setForeground(Formats.GOLD);
		p.add(geLabel);
		final JLabel haLabel = new JLabel(config.showHighAlch() ? Formats.gp(ha) + " HA" : "", SwingConstants.RIGHT);
		haLabel.setFont(FontManager.getRunescapeSmallFont());
		haLabel.setForeground(MUTED);
		p.add(haLabel);
		return p;
	}

	private static JPanel summaryLine(String label, long value, boolean signed)
	{
		final JPanel p = new JPanel(new BorderLayout());
		p.setOpaque(false);
		final JLabel l = new JLabel(label);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		final JLabel v = new JLabel(signed ? Formats.signedGp(value) : Formats.gp(value));
		v.setFont(FontManager.getRunescapeSmallFont());
		v.setForeground(signed ? Formats.colorFor(value) : Color.WHITE);
		v.setToolTipText(Formats.exact(value) + " gp");
		p.add(l, BorderLayout.WEST);
		p.add(v, BorderLayout.EAST);
		return p;
	}

	private static JPanel textLine(String label, String value)
	{
		final JPanel p = new JPanel(new BorderLayout());
		p.setOpaque(false);
		final JLabel l = new JLabel(label);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		final JLabel v = new JLabel(value);
		v.setFont(FontManager.getRunescapeSmallFont());
		v.setForeground(MUTED);
		p.add(l, BorderLayout.WEST);
		p.add(v, BorderLayout.EAST);
		return p;
	}

	private static JComponent separator()
	{
		final JPanel sep = new JPanel();
		sep.setBackground(ColorScheme.MEDIUM_GRAY_COLOR);
		sep.setPreferredSize(new Dimension(1, 1));
		return sep;
	}
}
