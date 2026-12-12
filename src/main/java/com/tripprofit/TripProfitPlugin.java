package com.tripprofit;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Provides;
import com.tripprofit.charges.ChargeTracker;
import com.tripprofit.export.ExportService;
import com.tripprofit.history.SessionHistory;
import com.tripprofit.kills.NpcIconService;
import com.tripprofit.model.KillEntry;
import com.tripprofit.model.ProfitResult;
import com.tripprofit.model.SessionRecord;
import com.tripprofit.model.Snapshot;
import com.tripprofit.ui.TripProfitPanel;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.events.ServerNpcLoot;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;
import net.runelite.client.util.WildcardMatcher;

/**
 * Trip Profit: press Start before a trip and End after it to see exactly what was
 * used and gained.
 *
 * <p>Threading: Swing button handlers run on the EDT, but reading item containers, varbits
 * and item compositions must happen on the client thread. Every action therefore hops to
 * the client thread with {@link ClientThread#invokeLater}, does all game reads and price
 * maths there, and hands an immutable result back to Swing with
 * {@link SwingUtilities#invokeLater}. {@link #startSnapshot} is only touched on the client thread.</p>
 *
 * <p>The running session's Start snapshot is saved to the RS profile config, so a client
 * restart or crash mid-trip doesn't lose it, and switching accounts restores the right one.</p>
 *
 * <p>While a session runs, {@link #onGameTick} re-snapshots every "Live update interval" seconds
 * and recalculates against the Start snapshot, so the side panel and {@link TripProfitOverlay}
 * show what has been used and gained so far. End does one final, fresh calculation.</p>
 *
 * <p>Finished sessions go into {@link SessionHistory} (global, capped by the History size
 * setting) and can be exported through {@link ExportService}.</p>
 */
@Slf4j
@PluginDescriptor(
	name = "Trip Profit",
	internalName = "trip-profit", // must match the plugin-hub file name; required for Filepath
	description = "Snapshot your inventory, gear, rune pouch and charges before and after a trip to see what you used and what you made",
	tags = {"profit", "loot", "supplies", "cost", "gp", "trip", "pvm", "boss", "charges"}
)
public class TripProfitPlugin extends Plugin
{
	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ItemManager itemManager;

	@Inject
	private Gson gson;

	@Inject
	private TripProfitConfig config;

	@Inject
	private SnapshotService snapshotService;

	@Inject
	private ChargeTracker chargeTracker;

	@Inject
	private LootingBagCache lootingBagCache;

	@Inject
	private KillTracker killTracker;

	@Inject
	private NpcIconService npcIconService;

	@Inject
	private ProfitCalculator calculator;

	@Inject
	private SessionHistory sessionHistory;

	@Inject
	private ExportService exportService;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private TripProfitOverlay overlay;

	private TripProfitPanel panel;
	private NavigationButton navButton;

	/** Start of the running session, or null. Client thread only. */
	private Snapshot startSnapshot;

	/** Latest live calculation for the running session, or null. Client thread only. */
	private ProfitResult liveResult;
	private long lastLiveUpdate;

	@Provides
	TripProfitConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(TripProfitConfig.class);
	}

	@Override
	protected void startUp()
	{
		sessionHistory.load();
		panel = new TripProfitPanel(this, itemManager, config, sessionHistory, exportService, npcIconService);

		final BufferedImage icon = ImageUtil.loadImageResource(getClass(), "icon.png");
		navButton = NavigationButton.builder()
			.tooltip("Trip Profit")
			.icon(icon)
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		overlayManager.add(overlay);

		// If the plugin is enabled while logged in, pick up state now instead of at next login
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				loadProfileState();
			}
		});
	}

	@Override
	protected void shutDown()
	{
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(overlay);
		panel.shutdown();
		panel = null;
		navButton = null;
		startSnapshot = null; // still persisted; restored when the plugin is re-enabled
		liveResult = null;
		npcIconService.clear();
	}

	/** True while a trip is running. Client thread (overlay render). */
	boolean isSessionActive()
	{
		return startSnapshot != null;
	}

	/** Latest live result, or null before the first update. Client thread (overlay render). */
	ProfitResult getLiveResult()
	{
		return liveResult;
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		// The server sends the looting bag whenever it's opened, checked, or its contents change
		// (deposits, banking it out). Remember it, since the container itself comes and goes.
		if (event.getContainerId() == InventoryID.LOOTING_BAG)
		{
			lootingBagCache.update(event.getItemContainer());
		}
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		if (startSnapshot == null)
		{
			return;
		}
		final long now = System.currentTimeMillis();
		if (now - lastLiveUpdate >= config.liveUpdateInterval() * 1000L)
		{
			lastLiveUpdate = now;
			updateLive();
		}
	}

	/** Re-snapshot and recalculate against Start. Client thread only. */
	private void updateLive()
	{
		// Right after login or a world hop the inventory may not have arrived yet; a snapshot
		// then would make everything look "used", so skip this round.
		if (client.getGameState() != GameState.LOGGED_IN || client.getItemContainer(InventoryID.INV) == null)
		{
			return;
		}
		final ProfitResult result = calculateAgainstStart(snapshotService.capture().getSnapshot());
		final List<KillEntry> kills = killTracker.getKills();
		liveResult = result;
		toPanel(p -> p.onLiveUpdate(result, kills));
	}

	private ProfitResult calculateAgainstStart(Snapshot end)
	{
		return calculator.calculate(
			startSnapshot,
			end,
			new ItemManagerPriceLookup(itemManager, config.priceSource()),
			config.groupDoses(),
			ignoredItemsPredicate());
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		// Logged into (possibly another) account: load its charges and any session in progress
		clientThread.invokeLater(this::loadProfileState);
	}

	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		final ChatMessageType type = event.getType();
		if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.SPAM)
		{
			return;
		}
		killTracker.onGameMessage(event.getMessage()); // pickpocket detection
		if (config.trackCharges())
		{
			chargeTracker.onGameMessage(event.getMessage());
		}
	}

	/** An NPC kill, attributed by the game's own loot tracker (see KillTracker). */
	@Subscribe
	public void onServerNpcLoot(ServerNpcLoot event)
	{
		killTracker.onServerNpcLoot(event.getComposition(), event.getItems());
	}

	/** Barrows/raids/chests and pickpockets, posted by RuneLite's Loot Tracker plugin. */
	@Subscribe
	public void onLootReceived(LootReceived event)
	{
		killTracker.onLootReceived(event);
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!TripProfitConfig.GROUP.equals(event.getGroup()) || panel == null)
		{
			return;
		}
		final String key = event.getKey();
		if (SessionHistory.KEY.equals(key) || TripProfitConfig.KEY_ACTIVE_SESSION.equals(key)
			|| TripProfitConfig.KEY_CHARGE_STATE.equals(key) || KillTracker.KEY_ACTIVE_KILLS.equals(key)
			|| LootingBagCache.KEY.equals(key))
		{
			return; // our own saved data, not a setting the user changed
		}
		if ("historySize".equals(key))
		{
			sessionHistory.applyLimit();
		}
		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				panel.rerender();
			}
		});
	}

	/** Called from the panel (EDT). */
	public void startSession()
	{
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() != GameState.LOGGED_IN)
			{
				toPanel(p -> p.showMessage("Log in before starting a session.", true));
				return;
			}

			final SnapshotService.Capture capture = snapshotService.capture();
			startSnapshot = capture.getSnapshot();
			persistSession();
			killTracker.start();
			log.info("Profit session started ({} item types, {} charged items)",
				capture.getItemTypes(), capture.getChargedItems());

			final String info = describe(capture);
			final long started = startSnapshot.getTimestamp();
			toPanel(p -> p.onSessionStarted(started, info));
			lastLiveUpdate = System.currentTimeMillis();
			updateLive(); // show an empty live breakdown straight away
		});
	}

	/** Called from the panel (EDT). */
	public void endSession()
	{
		clientThread.invokeLater(() ->
		{
			if (startSnapshot == null)
			{
				toPanel(p -> p.showMessage("No session is running. Press Start first.", true));
				return;
			}
			if (client.getGameState() != GameState.LOGGED_IN)
			{
				toPanel(p -> p.showMessage("Log in to end the session; your Start snapshot is saved.", true));
				return;
			}

			final SnapshotService.Capture end = snapshotService.capture();
			final ProfitResult result = calculateAgainstStart(end.getSnapshot());

			startSnapshot = null;
			liveResult = null;
			configManager.unsetRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_ACTIVE_SESSION);
			log.info("Profit session ended: net GE {}, net HA {}, {} used, {} gained, {} charge rows",
				result.getNetGe(), result.getNetHa(), result.getUsed().size(), result.getGained().size(), result.getCharges().size());

			final SessionRecord record = SessionRecord.create(accountName(), result);
			record.setKills(killTracker.getKills());
			killTracker.stop();
			if (config.historySize() > 0)
			{
				sessionHistory.add(record);
			}
			toPanel(p -> p.onSessionEnded(record));
		});
	}

	/** Discard the running session without calculating anything. Called from the panel (EDT). */
	public void cancelSession()
	{
		clientThread.invokeLater(() ->
		{
			startSnapshot = null;
			liveResult = null;
			killTracker.stop();
			configManager.unsetRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_ACTIVE_SESSION);
			toPanel(TripProfitPanel::onSessionCancelled);
		});
	}

	/** Display name of the logged-in player, for history and exports. Client thread only. */
	private String accountName()
	{
		final Player player = client.getLocalPlayer();
		if (player == null || player.getName() == null)
		{
			return "";
		}
		// sanitize: player names can contain non-breaking spaces
		return Text.sanitize(player.getName());
	}

	private void loadProfileState()
	{
		chargeTracker.load();
		lootingBagCache.load();

		startSnapshot = null;
		liveResult = null;
		lastLiveUpdate = 0; // a restored session gets a live update on the next tick
		final String json = configManager.getRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_ACTIVE_SESSION);
		if (json != null && !json.isEmpty())
		{
			try
			{
				startSnapshot = gson.fromJson(json, Snapshot.class);
			}
			catch (JsonParseException e)
			{
				log.warn("Discarding unreadable saved session", e);
			}
		}

		killTracker.load(startSnapshot != null);

		if (startSnapshot != null)
		{
			log.debug("Restored running session from {}", startSnapshot.getTimestamp());
			final long started = startSnapshot.getTimestamp();
			toPanel(p -> p.onSessionStarted(started, "Restored session in progress"));
		}
		else
		{
			toPanel(TripProfitPanel::onNoSession);
		}
	}

	private void persistSession()
	{
		configManager.setRSProfileConfiguration(TripProfitConfig.GROUP, TripProfitConfig.KEY_ACTIVE_SESSION, gson.toJson(startSnapshot));
	}

	private Predicate<String> ignoredItemsPredicate()
	{
		final List<String> patterns = new ArrayList<>();
		for (String s : config.ignoredItems().split(","))
		{
			final String p = s.trim().toLowerCase(Locale.ROOT);
			if (!p.isEmpty())
			{
				patterns.add(p);
			}
		}
		return name ->
		{
			final String lower = name.toLowerCase(Locale.ROOT);
			for (String p : patterns)
			{
				if (WildcardMatcher.matches(p, lower))
				{
					return true;
				}
			}
			return false;
		};
	}

	private static String describe(SnapshotService.Capture c)
	{
		final StringBuilder sb = new StringBuilder("Captured ").append(c.getItemTypes()).append(" item types");
		if (c.getPouchRuneStacks() > 0)
		{
			sb.append(", rune pouch");
		}
		if (c.isQuiver())
		{
			sb.append(", quiver");
		}
		if (c.isLootingBag())
		{
			sb.append(", looting bag (last seen ")
				.append(new SimpleDateFormat("HH:mm").format(new Date(c.getLootingBagUpdatedAt())))
				.append(')');
		}
		if (c.getChargedItems() > 0)
		{
			sb.append(", ").append(c.getChargedItems()).append(" charged");
		}
		return sb.toString();
	}

	private interface PanelAction
	{
		void run(TripProfitPanel panel);
	}

	private void toPanel(PanelAction action)
	{
		SwingUtilities.invokeLater(() ->
		{
			// panel is null if the plugin was turned off while work was queued
			if (panel != null)
			{
				action.run(panel);
			}
		});
	}
}
