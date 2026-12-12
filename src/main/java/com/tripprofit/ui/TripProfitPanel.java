package com.tripprofit.ui;

import com.tripprofit.Formats;
import com.tripprofit.TripProfitConfig;
import com.tripprofit.TripProfitPlugin;
import com.tripprofit.export.ExportAction;
import com.tripprofit.export.ExportService;
import com.tripprofit.history.SessionHistory;
import com.tripprofit.kills.NpcIconService;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;

/**
 * Side panel with two tabs:
 * <ul>
 *   <li><b>Session</b>: status and Start/End. While a trip runs it shows the live breakdown
 *   (refreshed every "Live update interval" seconds); afterwards, the final result.</li>
 *   <li><b>History</b>: previous sessions; click one to re-open its full breakdown.</li>
 * </ul>
 * Both show results with the same {@link ResultsView}, which carries the CSV / Discord / Image
 * export row. Every method here runs on the Swing EDT; the plugin marshals results onto it.
 * PluginPanel wraps itself in a scroll pane, so long lists scroll automatically.
 */
public class TripProfitPanel extends PluginPanel
{
	private static final Color START_BG = new Color(0x2E, 0x7D, 0x32);
	private static final Color START_HOVER = new Color(0x38, 0x8E, 0x3C);
	private static final Color END_BG = new Color(0xA3, 0x2A, 0x2A);
	private static final Color END_HOVER = new Color(0xB8, 0x35, 0x35);
	private static final Color MUTED = ResultsView.MUTED;

	// Fixed CSS width makes the HTML label wrap inside the narrow side panel
	private static final String START_NOTICE = "<html><body style='width: 160px'>"
		+ "<b>Before you start</b><br>"
		+ "- 'Check' charged weapons (trident, sang, shadow, blowpipe...) so their charges are known<br>"
		+ "- Open or 'Check' your looting bag so its contents are counted"
		+ "</body></html>";
	private static final String END_NOTICE = "<html><body style='width: 160px'>"
		+ "<b>Before you end</b><br>"
		+ "- 'Check' charged weapons again so charge usage is accurate<br>"
		+ "- Open or 'Check' your looting bag if you added loot to it"
		+ "</body></html>";

	private final TripProfitPlugin plugin;
	private final TripProfitConfig config;
	private final SessionHistory history;
	private final ExportService exportService;

	private final JLabel sessionTab = new JLabel("Session", SwingConstants.CENTER);
	private final JLabel historyTab = new JLabel("History", SwingConstants.CENTER);
	private final JLabel messageLabel = new JLabel();
	private final JPanel tabContent = new JPanel(new BorderLayout());

	private final JPanel sessionCard = new JPanel(new GridBagLayout());
	private final JLabel statusDot = new JLabel("●");
	private final JLabel statusLabel = new JLabel();
	/** Reminder under Start/End: what to check before starting, or before ending. */
	private final JLabel noticeLabel = new JLabel();
	private final JButton startButton = new JButton("Start Trip");
	private final JButton endButton = new JButton("End Trip");
	private final ResultsView liveView;
	private final HistoryPanel historyPanel;
	private final Timer clock;

	private boolean active;
	private long sessionStart;

	public TripProfitPanel(TripProfitPlugin plugin, ItemManager itemManager, TripProfitConfig config,
		SessionHistory history, ExportService exportService, NpcIconService npcIcons)
	{
		super();
		this.plugin = plugin;
		this.config = config;
		this.history = history;
		this.exportService = exportService;

		final PanelActions actions = new PanelActions();
		liveView = new ResultsView(itemManager, npcIcons, config, actions);
		historyPanel = new HistoryPanel(itemManager, npcIcons, config, actions);

		setLayout(new BorderLayout());
		setBorder(new EmptyBorder(10, 10, 10, 10));

		final JPanel content = new JPanel(new GridBagLayout());
		content.setOpaque(false);
		final GridBagConstraints c = ResultsView.column();

		final JLabel title = new JLabel("Trip Profit");
		title.setFont(FontManager.getRunescapeBoldFont().deriveFont(18f));
		title.setForeground(Formats.GOLD);
		content.add(title, c);
		c.gridy++;

		c.insets = new Insets(6, 0, 0, 0);
		content.add(buildTabBar(), c);
		c.gridy++;

		messageLabel.setFont(FontManager.getRunescapeSmallFont());
		messageLabel.setForeground(MUTED);
		c.insets = new Insets(6, 0, 0, 0);
		content.add(messageLabel, c);
		c.gridy++;

		tabContent.setOpaque(false);
		c.insets = new Insets(6, 0, 0, 0);
		content.add(tabContent, c);

		add(content, BorderLayout.NORTH);

		buildSessionCard();

		clock = new Timer(1000, e -> updateStatus());
		clock.setRepeats(true);

		refreshHistory();
		selectTab(false);
		onNoSession();
	}

	// ------------------------------------------------------------------ layout

	private JComponent buildTabBar()
	{
		final JPanel bar = new JPanel(new GridLayout(1, 2));
		bar.setOpaque(false);
		for (JLabel tab : new JLabel[]{sessionTab, historyTab})
		{
			tab.setFont(FontManager.getRunescapeBoldFont());
			tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			tab.setOpaque(true);
			bar.add(tab);
		}
		sessionTab.addMouseListener(clickListener(() -> selectTab(false)));
		historyTab.addMouseListener(clickListener(() -> selectTab(true)));
		return bar;
	}

	private void buildSessionCard()
	{
		sessionCard.setOpaque(false);
		final GridBagConstraints c = ResultsView.column();

		final JPanel status = new JPanel(new BorderLayout(6, 0));
		status.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		status.setBorder(new EmptyBorder(6, 8, 6, 8));
		statusDot.setFont(FontManager.getRunescapeFont());
		statusLabel.setFont(FontManager.getRunescapeSmallFont());
		status.add(statusDot, BorderLayout.WEST);
		status.add(statusLabel, BorderLayout.CENTER);
		sessionCard.add(status, c);
		c.gridy++;

		styleButton(startButton, START_BG, START_HOVER);
		styleButton(endButton, END_BG, END_HOVER);
		startButton.addActionListener(e -> onStartPressed());
		endButton.addActionListener(e ->
		{
			setButtonsBusy();
			plugin.endSession();
		});
		c.insets = new Insets(8, 0, 0, 0);
		sessionCard.add(startButton, c);
		c.gridy++;
		c.insets = new Insets(4, 0, 0, 0);
		sessionCard.add(endButton, c);
		c.gridy++;

		noticeLabel.setFont(FontManager.getRunescapeSmallFont());
		noticeLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		noticeLabel.setOpaque(true);
		noticeLabel.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		noticeLabel.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, Formats.GOLD),
			new EmptyBorder(5, 7, 5, 6)));
		c.insets = new Insets(6, 0, 0, 0);
		sessionCard.add(noticeLabel, c);
		c.gridy++;

		c.insets = new Insets(10, 0, 0, 0);
		sessionCard.add(liveView, c);
	}

	private void selectTab(boolean history)
	{
		styleTab(sessionTab, !history);
		styleTab(historyTab, history);
		tabContent.removeAll();
		tabContent.add(history ? historyPanel : sessionCard, BorderLayout.NORTH);
		tabContent.revalidate();
		tabContent.repaint();
	}

	private static void styleTab(JLabel tab, boolean selected)
	{
		tab.setBackground(selected ? ColorScheme.DARKER_GRAY_COLOR : ColorScheme.DARK_GRAY_COLOR);
		tab.setForeground(selected ? Color.WHITE : MUTED);
		tab.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 0, 2, 0, selected ? Formats.GOLD : ColorScheme.MEDIUM_GRAY_COLOR),
			new EmptyBorder(6, 0, 4, 0)));
	}

	// ------------------------------------------------------------------ plugin → panel

	public void onSessionStarted(long startTime, String info)
	{
		active = true;
		sessionStart = startTime;
		liveView.setRecord(null);
		selectTab(false);
		showMessage(info, false);
		updateStatus();
		clock.start();
	}

	/** Live breakdown of the running trip. Ignored if the session has already ended. */
	public void onLiveUpdate(ProfitResult result, List<KillEntry> kills)
	{
		if (active)
		{
			liveView.setLive(result, kills);
		}
	}

	/** @param record the finished session; already added to history by the plugin. */
	public void onSessionEnded(SessionRecord record)
	{
		active = false;
		clock.stop();
		liveView.setRecord(record);
		refreshHistory();
		showMessage(record.getResult().isEmpty() ? "Nothing changed during this session." : "Session ended at "
			+ new SimpleDateFormat("HH:mm").format(new Date(record.getEndTime())), false);
		updateStatus();
	}

	public void onSessionCancelled()
	{
		onNoSession();
		showMessage("Session discarded.", false);
	}

	public void onNoSession()
	{
		active = false;
		clock.stop();
		if (liveView.isLive())
		{
			liveView.setRecord(null); // a discarded trip's live numbers are meaningless now
		}
		updateStatus();
		if (liveView.getRecord() == null)
		{
			showMessage("Press Start before your trip, End after it.", false);
		}
	}

	public void showMessage(String text, boolean error)
	{
		messageLabel.setText(text == null ? "" : "<html>" + text + "</html>");
		messageLabel.setForeground(error ? Formats.LOSS : MUTED);
		updateStatus(); // re-enables buttons after a failed action
	}

	/** Reload the history list from {@link SessionHistory}. */
	public void refreshHistory()
	{
		historyPanel.setRecords(history.getRecords());
		historyTab.setText("History (" + history.size() + ")");
	}

	/** Re-draw results, e.g. after a display setting changed. */
	public void rerender()
	{
		liveView.render();
		refreshHistory();
	}

	public void shutdown()
	{
		clock.stop();
	}

	// ------------------------------------------------------------------ actions

	/** Export and history actions shared by the live result and the History tab. */
	private final class PanelActions implements HistoryPanel.Actions
	{
		@Override
		public void export(SessionRecord record, ExportAction action)
		{
			exportService.export(TripProfitPanel.this, record, action, TripProfitPanel.this::showMessage);
		}

		@Override
		public void exportMany(List<SessionRecord> records, ExportAction action)
		{
			exportService.exportMany(TripProfitPanel.this, records, action, TripProfitPanel.this::showMessage);
		}

		@Override
		public void rename(SessionRecord record)
		{
			final Object input = JOptionPane.showInputDialog(TripProfitPanel.this,
				"Name this session (leave empty to clear the name):", "Trip Profit",
				JOptionPane.PLAIN_MESSAGE, null, null, record.hasName() ? record.getName() : "");
			if (input == null)
			{
				return; // cancelled
			}
			final String name = SessionRecord.cleanName(input.toString());
			record.setName(name); // also covers a session that isn't in history (history size 0)
			history.rename(record.getId(), name);
			liveView.render();
			refreshHistory();
			showMessage(name == null ? "Session name cleared." : "Session renamed.", false);
		}

		@Override
		public void delete(SessionRecord record)
		{
			history.delete(record.getId());
			refreshHistory();
			showMessage("Session deleted.", false);
		}

		@Override
		public void clearAll()
		{
			final int choice = JOptionPane.showConfirmDialog(TripProfitPanel.this,
				"Delete all " + history.size() + " saved sessions? This can't be undone.",
				"Trip Profit", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (choice == JOptionPane.YES_OPTION)
			{
				history.clear();
				refreshHistory();
				showMessage("History cleared.", false);
			}
		}
	}

	private void onStartPressed()
	{
		if (active && config.confirmRestart())
		{
			final int choice = JOptionPane.showConfirmDialog(this,
				"A session is already running. Discard it and start a new one?",
				"Trip Profit", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (choice != JOptionPane.YES_OPTION)
			{
				return;
			}
		}
		setButtonsBusy();
		plugin.startSession();
	}

	private void setButtonsBusy()
	{
		startButton.setEnabled(false);
		endButton.setEnabled(false);
	}

	private void updateStatus()
	{
		if (active)
		{
			statusDot.setForeground(Formats.PROFIT);
			statusLabel.setForeground(Color.WHITE);
			statusLabel.setText("Session active  " + Formats.duration(System.currentTimeMillis() - sessionStart));
			startButton.setText("Restart Trip");
		}
		else
		{
			statusDot.setForeground(MUTED);
			statusLabel.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			statusLabel.setText("No active session");
			startButton.setText("Start Trip");
		}
		startButton.setEnabled(true);
		endButton.setEnabled(active);
		setNotice(active ? END_NOTICE : START_NOTICE);
	}

	/** Only touch the label when the text changes; updateStatus runs every second while active. */
	private void setNotice(String html)
	{
		if (!html.equals(noticeLabel.getText()))
		{
			noticeLabel.setText(html);
		}
	}

	// ------------------------------------------------------------------ helpers

	private static MouseAdapter clickListener(Runnable r)
	{
		return new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				r.run();
			}
		};
	}

	private static void styleButton(JButton b, Color bg, Color hover)
	{
		b.setFont(FontManager.getRunescapeBoldFont());
		b.setForeground(Color.WHITE);
		b.setBackground(bg);
		b.setFocusPainted(false);
		b.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		b.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseEntered(MouseEvent e)
			{
				if (b.isEnabled())
				{
					b.setBackground(hover);
				}
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				b.setBackground(bg);
			}
		});
	}
}
