package com.tripprofit.ui;

import com.tripprofit.Formats;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.export.ExportAction;
import com.tripprofit.kills.NpcIconService;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.SessionRecord;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The History tab: a list of finished sessions, and the detail view for one of them.
 * Click an entry to open it; right-click to save, copy or delete it. "Select" switches to
 * selection mode, where entries get checkboxes and the chosen sessions can be saved or copied
 * together as one CSV or JSON. EDT only.
 */
class HistoryPanel extends JPanel
{
	interface Actions extends ResultsView.Actions
	{
		void delete(SessionRecord record);

		void clearAll();

		/** Export several sessions as one file / clipboard text (CSV or JSON). */
		void exportMany(List<SessionRecord> records, ExportAction action);
	}

	/** The batch exports offered in selection mode. */
	private static final ExportAction[] BATCH_SAVE = {ExportAction.SAVE_CSV, ExportAction.SAVE_JSON};
	private static final ExportAction[] BATCH_COPY = {ExportAction.COPY_CSV, ExportAction.COPY_JSON};

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm");

	private final Actions actions;
	private final ResultsView detailView;

	private List<SessionRecord> records = new ArrayList<>();
	private SessionRecord open;
	/** Selection mode: clicking an entry ticks it instead of opening it. */
	private boolean selecting;
	private final Set<String> selectedIds = new LinkedHashSet<>();

	HistoryPanel(ItemManager itemManager, NpcIconService npcIcons, TripProfitConfig config, Actions actions)
	{
		super(new GridBagLayout());
		this.actions = actions;
		this.detailView = new ResultsView(itemManager, npcIcons, config, actions);
		setOpaque(false);
		render();
	}

	void setRecords(List<SessionRecord> records)
	{
		this.records = records;
		// Drop selections for sessions that no longer exist (deleted / trimmed)
		selectedIds.removeIf(id -> records.stream().noneMatch(r -> r.getId().equals(id)));
		if (records.isEmpty())
		{
			selecting = false;
		}
		if (open != null && records.stream().noneMatch(r -> r.getId().equals(open.getId())))
		{
			open = null; // the open session was deleted
		}
		render();
	}

	/** Re-draw after a display setting changed. */
	void rerender()
	{
		render();
	}

	/** Open one session's details (e.g. the one that just ended). */
	void open(SessionRecord record)
	{
		open = record;
		render();
	}

	private void render()
	{
		removeAll();
		if (open != null)
		{
			renderDetail();
		}
		else
		{
			renderList();
		}
		revalidate();
		repaint();
	}

	// ------------------------------------------------------------------ list

	private void renderList()
	{
		final GridBagConstraints c = ResultsView.column();

		final JPanel header = new JPanel(new BorderLayout());
		header.setOpaque(false);
		final JLabel title = new JLabel("Recent sessions (" + records.size() + ")");
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(Color.WHITE);
		header.add(title, BorderLayout.WEST);
		if (!records.isEmpty())
		{
			final JPanel links = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
			links.setOpaque(false);
			if (selecting)
			{
				links.add(link("Done", Formats.GOLD, () -> setSelecting(false)));
			}
			else
			{
				links.add(link("Select", Formats.GOLD, () -> setSelecting(true)));
				links.add(link("Clear all", Formats.LOSS, actions::clearAll));
			}
			header.add(links, BorderLayout.EAST);
		}
		add(header, c);
		c.gridy++;

		if (selecting && !records.isEmpty())
		{
			c.insets = new Insets(6, 0, 0, 0);
			add(selectionBar(), c);
			c.gridy++;
		}

		if (records.isEmpty())
		{
			final JLabel empty = new JLabel("<html>No finished sessions yet. They appear here after you press End.</html>");
			empty.setFont(FontManager.getRunescapeSmallFont());
			empty.setForeground(ResultsView.MUTED);
			c.insets = new Insets(8, 0, 0, 0);
			add(empty, c);
			return;
		}

		c.insets = new Insets(6, 0, 0, 0);
		for (SessionRecord r : records)
		{
			add(entry(r), c);
			c.gridy++;
		}
	}

	private JPanel entry(SessionRecord r)
	{
		final boolean ticked = selectedIds.contains(r.getId());
		final JPanel p = new JPanel(new BorderLayout(6, 0));
		p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		// A gold edge marks selected sessions
		p.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, ticked ? Formats.GOLD : ColorScheme.DARKER_GRAY_COLOR),
			new EmptyBorder(6, 5, 6, 8)));
		p.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		p.setToolTipText(selecting
			? "Click to select or unselect"
			: "Click to open · right-click to save, copy or delete");

		if (selecting)
		{
			final JCheckBox box = new JCheckBox();
			box.setOpaque(false);
			box.setFocusable(false);
			box.setSelected(ticked);
			box.addActionListener(e -> toggle(r));
			p.add(box, BorderLayout.WEST);
		}

		final JPanel content = new JPanel(new GridBagLayout());
		content.setOpaque(false);
		p.add(content, BorderLayout.CENTER);

		final GridBagConstraints c = ResultsView.column();
		final ZoneId zone = ZoneId.systemDefault();

		if (r.hasName())
		{
			final JLabel name = new JLabel(r.getName());
			name.setFont(FontManager.getRunescapeBoldFont());
			name.setForeground(Color.WHITE);
			content.add(name, c);
			c.gridy++;
		}
		// With a name, the date drops to the muted secondary colour
		content.add(pair(WHEN.format(Instant.ofEpochMilli(r.getStartTime()).atZone(zone)),
			r.hasName() ? ResultsView.MUTED : Color.WHITE,
			Formats.duration(r.getDurationMillis()), ResultsView.MUTED), c);
		c.gridy++;
		content.add(pair(r.getAccount() == null ? "" : r.getAccount(), ResultsView.MUTED,
			Formats.signedGp(r.getNetGe()) + " GE", Formats.colorFor(r.getNetGe())), c);
		c.gridy++;
		if (!r.getKills().isEmpty())
		{
			// "Vorkath x37, Spawn x2" — what this trip was about, at a glance
			final StringBuilder sb = new StringBuilder();
			for (KillEntry k : r.getKills().subList(0, Math.min(3, r.getKills().size())))
			{
				sb.append(sb.length() == 0 ? "" : ", ").append(k.getName()).append(" x").append(k.getCount());
			}
			final JLabel kills = new JLabel(sb.toString());
			kills.setFont(FontManager.getRunescapeSmallFont());
			kills.setForeground(Formats.GOLD);
			c.insets = new Insets(2, 0, 0, 0);
			content.add(kills, c);
			c.gridy++;
		}
		if (r.getTopCosts() != null && !r.getTopCosts().isEmpty())
		{
			final JLabel top = new JLabel("Top costs: " + String.join(", ", r.getTopCosts().subList(0, Math.min(3, r.getTopCosts().size()))));
			top.setFont(FontManager.getRunescapeSmallFont());
			top.setForeground(ResultsView.MUTED);
			c.insets = new Insets(2, 0, 0, 0);
			content.add(top, c);
		}

		final JPopupMenu menu = new JPopupMenu();
		menu.add(menuItem("Open", () -> open(r)));
		menu.add(menuItem(r.hasName() ? "Rename..." : "Name...", () -> actions.rename(r)));
		menu.addSeparator();
		for (ExportAction action : ExportAction.values())
		{
			if (action == ExportAction.COPY_CSV)
			{
				menu.addSeparator(); // save actions above, copy actions below
			}
			menu.add(menuItem(action.getMenuLabel(), () -> actions.export(r, action)));
		}
		menu.addSeparator();
		menu.add(menuItem("Delete", () -> actions.delete(r)));

		p.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					if (selecting)
					{
						toggle(r);
					}
					else
					{
						open(r);
					}
				}
			}

			@Override
			public void mousePressed(MouseEvent e)
			{
				maybePopup(e);
			}

			@Override
			public void mouseReleased(MouseEvent e)
			{
				maybePopup(e);
			}

			private void maybePopup(MouseEvent e)
			{
				// isPopupTrigger fires on press on macOS/Linux and on release on Windows
				if (e.isPopupTrigger())
				{
					menu.show(e.getComponent(), e.getX(), e.getY());
				}
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				p.setBackground(ColorScheme.DARKER_GRAY_HOVER_COLOR);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
			}
		});
		return p;
	}

	// ------------------------------------------------------------------ selection

	private void setSelecting(boolean on)
	{
		selecting = on;
		if (!on)
		{
			selectedIds.clear();
		}
		render();
	}

	private void toggle(SessionRecord r)
	{
		if (!selectedIds.remove(r.getId()))
		{
			selectedIds.add(r.getId());
		}
		render();
	}

	/** Selected sessions, in list order (newest first); exports re-sort them oldest first. */
	private List<SessionRecord> selectedRecords()
	{
		final List<SessionRecord> out = new ArrayList<>();
		for (SessionRecord r : records)
		{
			if (selectedIds.contains(r.getId()))
			{
				out.add(r);
			}
		}
		return out;
	}

	/** "3 of 12 selected · All · None", then Save / Copy rows for CSV and JSON. */
	private JPanel selectionBar()
	{
		final JPanel bar = new JPanel(new GridBagLayout());
		bar.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		bar.setBorder(new EmptyBorder(6, 8, 7, 8));
		final GridBagConstraints c = ResultsView.column();

		final JPanel top = new JPanel(new BorderLayout());
		top.setOpaque(false);
		final JLabel count = new JLabel(selectedIds.size() + " of " + records.size() + " selected");
		count.setFont(FontManager.getRunescapeSmallFont());
		count.setForeground(Color.WHITE);
		top.add(count, BorderLayout.WEST);
		final JPanel quick = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
		quick.setOpaque(false);
		quick.add(link("All", Formats.GOLD, () ->
		{
			records.forEach(r -> selectedIds.add(r.getId()));
			render();
		}));
		quick.add(link("None", Formats.GOLD, () ->
		{
			selectedIds.clear();
			render();
		}));
		top.add(quick, BorderLayout.EAST);
		bar.add(top, c);
		c.gridy++;

		c.insets = new Insets(6, 0, 0, 0);
		bar.add(batchRow("Save selected to one file", BATCH_SAVE), c);
		c.gridy++;
		c.insets = new Insets(4, 0, 0, 0);
		bar.add(batchRow("Copy selected to clipboard", BATCH_COPY), c);
		return bar;
	}

	private JPanel batchRow(String title, ExportAction[] batchActions)
	{
		final JPanel row = new JPanel(new BorderLayout(0, 2));
		row.setOpaque(false);
		final JLabel label = new JLabel(title);
		label.setFont(FontManager.getRunescapeSmallFont());
		label.setForeground(ResultsView.MUTED);
		row.add(label, BorderLayout.NORTH);

		final JPanel buttons = new JPanel(new GridLayout(1, 0, 4, 0));
		buttons.setOpaque(false);
		for (ExportAction action : batchActions)
		{
			final String tip = (action.isSave() ? "Save the selected sessions as one " : "Copy the selected sessions as ")
				+ action.getShortLabel() + (action.isSave() ? " file" : " text");
			final JButton b = ResultsView.smallButton(action.getShortLabel(), tip,
				() -> actions.exportMany(selectedRecords(), action));
			b.setEnabled(!selectedIds.isEmpty());
			buttons.add(b);
		}
		row.add(buttons, BorderLayout.CENTER);
		return row;
	}

	// ------------------------------------------------------------------ detail

	private void renderDetail()
	{
		final GridBagConstraints c = ResultsView.column();
		final SessionRecord r = open;

		final JPanel nav = new JPanel(new BorderLayout());
		nav.setOpaque(false);
		nav.add(link("← All sessions", Formats.GOLD, () ->
		{
			open = null;
			render();
		}), BorderLayout.WEST);
		nav.add(link("Delete", Formats.LOSS, () -> actions.delete(r)), BorderLayout.EAST);
		add(nav, c);
		c.gridy++;

		final JLabel when = new JLabel(WHEN.format(Instant.ofEpochMilli(r.getStartTime()).atZone(ZoneId.systemDefault()))
			+ (r.getAccount() == null || r.getAccount().isEmpty() ? "" : "  ·  " + r.getAccount()));
		when.setFont(FontManager.getRunescapeSmallFont());
		when.setForeground(ResultsView.MUTED);
		c.insets = new Insets(6, 0, 4, 0);
		add(when, c);
		c.gridy++;

		c.insets = new Insets(0, 0, 0, 0);
		if (detailView.getRecord() != r)
		{
			detailView.setRecord(r);
		}
		else
		{
			detailView.render();
		}
		add(detailView, c);
	}

	// ------------------------------------------------------------------ helpers

	private static JPanel pair(String left, Color leftColor, String right, Color rightColor)
	{
		final JPanel p = new JPanel(new BorderLayout(6, 0));
		p.setOpaque(false);
		final JLabel l = new JLabel(left);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(leftColor);
		final JLabel rr = new JLabel(right);
		rr.setFont(FontManager.getRunescapeSmallFont());
		rr.setForeground(rightColor);
		p.add(l, BorderLayout.CENTER);
		p.add(rr, BorderLayout.EAST);
		return p;
	}

	private static JMenuItem menuItem(String text, Runnable action)
	{
		final JMenuItem item = new JMenuItem(text);
		item.addActionListener(e -> action.run());
		return item;
	}

	static JLabel link(String text, Color color, Runnable action)
	{
		final JLabel l = new JLabel(text);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(color);
		l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		l.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				action.run();
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				l.setForeground(color.brighter());
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				l.setForeground(color);
			}
		});
		return l;
	}
}
