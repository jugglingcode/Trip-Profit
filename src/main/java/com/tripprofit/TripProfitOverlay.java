package com.tripprofit;

import com.tripprofit.model.ProfitResult;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

/**
 * Small on-screen box showing whether a trip is running and, optionally, its live net profit.
 *
 * <p>Movable is RuneLite's standard overlay behaviour: hold ALT and drag to reposition it
 * (right-click while holding ALT to reset). The position is remembered by RuneLite.</p>
 *
 * <p>Rendered on the client thread, which is also where the plugin updates its session
 * state, so reading it here needs no synchronization.</p>
 */
class TripProfitOverlay extends OverlayPanel
{
	private final TripProfitPlugin plugin;
	private final TripProfitConfig config;
	private final Client client;

	@Inject
	TripProfitOverlay(TripProfitPlugin plugin, TripProfitConfig config, Client client)
	{
		super(plugin);
		this.plugin = plugin;
		this.config = config;
		this.client = client;
		setPosition(OverlayPosition.TOP_LEFT);
		setMovable(true);
		setSnappable(true);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.showOverlay() || client.getGameState() != GameState.LOGGED_IN)
		{
			return null;
		}

		final boolean active = plugin.isSessionActive();

		if (config.overlayStatus())
		{
			panelComponent.getChildren().add(TitleComponent.builder()
				.text(active ? "Trip Started" : "Trip Not Started")
				.color(active ? Formats.PROFIT : Formats.LOSS)
				.build());
		}

		if (config.overlaySession() && active)
		{
			final ProfitResult live = plugin.getLiveResult();
			if (live != null)
			{
				final long net = live.getNetGe();
				panelComponent.getChildren().add(LineComponent.builder()
					.left("Session")
					.right(Formats.signedGp(net) + " gp")
					.rightColor(Formats.colorFor(net))
					.build());
			}
			else
			{
				panelComponent.getChildren().add(LineComponent.builder()
					.left("Session")
					.right("...")
					.build());
			}
		}

		if (panelComponent.getChildren().isEmpty())
		{
			return null;
		}
		return super.render(graphics);
	}
}
