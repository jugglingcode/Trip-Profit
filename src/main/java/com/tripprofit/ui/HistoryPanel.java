package com.tripprofit.ui;

import com.tripprofit.Formats;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.export.ExportAction;
import com.tripprofit.model.SessionRecord;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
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
 * Click an entry to open it; right-click for export/delete. EDT only.
 */
class HistoryPanel extends JPanel
{
	interface Actions extends ResultsView.Actions
	{
		void delete(SessionRecord record);

		void clearAll();
	}

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm");

	private final Actions actions;
	private final ResultsView detailView;

	private List<SessionRecord> records = new ArrayList<>();
	private SessionRecord open;

	HistoryPanel(ItemManager itemManager, TripProfitConfig config, Actions actions)
	{
		super(new GridBagLayout());
		this.actions = actions;
		this.detailView = new ResultsView(itemManager, config, actions);
		setOpaque(false);
		render();
	}

	void setRecords(List<SessionRecord> records)
	{
		this.records = records;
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
			header.add(link("Clear all", Formats.LOSS, actions::clearAll), BorderLayout.EAST);
		}
		add(header, c);
		c.gridy++;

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
		final JPanel p = new JPanel(new GridBagLayout());
		p.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		p.setBorder(new EmptyBorder(6, 8, 6, 8));
		p.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		p.setToolTipText("Click to open · right-click to save, copy or delete");

		final GridBagConstraints c = ResultsView.column();
		final ZoneId zone = ZoneId.systemDefault();

		p.add(pair(WHEN.format(Instant.ofEpochMilli(r.getStartTime()).atZone(zone)), Color.WHITE,
			Formats.duration(r.getDurationMillis()), ResultsView.MUTED), c);
		c.gridy++;
		p.add(pair(r.getAccount() == null ? "" : r.getAccount(), ResultsView.MUTED,
			Formats.signedGp(r.getNetGe()) + " GE", Formats.colorFor(r.getNetGe())), c);
		c.gridy++;
		if (r.getTopCosts() != null && !r.getTopCosts().isEmpty())
		{
			final JLabel top = new JLabel("Top costs: " + String.join(", ", r.getTopCosts().subList(0, Math.min(3, r.getTopCosts().size()))));
			top.setFont(FontManager.getRunescapeSmallFont());
			top.setForeground(ResultsView.MUTED);
			c.insets = new Insets(2, 0, 0, 0);
			p.add(top, c);
		}

		final JPopupMenu menu = new JPopupMenu();
		menu.add(menuItem("Open", () -> open(r)));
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
					open(r);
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
