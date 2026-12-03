package com.tripprofit.export;

import com.tripprofit.model.SessionRecord;
import java.awt.Component;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.inject.Inject;
import javax.inject.Singleton;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.Filepath;

/**
 * The three export actions. Called on the EDT; each reports back through {@link Feedback}
 * so the panel can show "Copied to clipboard" etc. in its status line.
 *
 * <p>File access goes through RuneLite's {@link Filepath} (required for Plugin Hub plugins):
 * the CSV location comes from a {@link Filepath.Chooser}, so the plugin can only write where
 * the user explicitly chose to save.</p>
 */
@Slf4j
@Singleton
public class ExportService
{
	public interface Feedback
	{
		void show(String message, boolean error);
	}

	/** How long to wait for item icons before drawing the image anyway. */
	private static final int ICON_TIMEOUT_MS = 2000;
	private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

	private final ItemManager itemManager;
	/** Folder of the last export, so the next save dialog opens there. */
	private Filepath lastDirectory;

	@Inject
	ExportService(ItemManager itemManager)
	{
		this.itemManager = itemManager;
	}

	// ------------------------------------------------------------------ CSV

	public void exportCsv(Component parent, SessionRecord record, Feedback feedback)
	{
		final Filepath.Chooser chooser = new Filepath.Chooser() // choosers are single-use
			.setIsSave()
			.setAcceptsFiles()
			.setDialogTitle("Export session to CSV")
			.addExtensionFilter("CSV spreadsheet (*.csv)", "csv")
			.setDefaultExtension("csv");
		if (lastDirectory != null)
		{
			chooser.setCurrentDirectory(lastDirectory); // must come before setFileName
		}
		chooser.setFileName(defaultFileName(record));

		final List<Filepath> selected = chooser.showDialog(parent);
		if (selected == null || selected.isEmpty())
		{
			return; // cancelled
		}

		final Filepath file = selected.get(0);
		if (file.exists() && JOptionPane.showConfirmDialog(parent, file.getFileName() + " already exists. Replace it?",
			"Export CSV", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
		{
			return;
		}
		if (!file.isRoot())
		{
			lastDirectory = file.getParent();
		}

		try
		{
			// Filepath.write(String) writes UTF-8; the BOM makes Excel read it as UTF-8 too
			file.write("\uFEFF" + CsvExporter.toCsv(record, ZoneId.systemDefault()));
			log.debug("Exported session {} to {}", record.getId(), file);
			feedback.show("Saved " + file.getFileName(), false);
		}
		catch (IOException e)
		{
			log.warn("CSV export failed", e);
			feedback.show("Couldn't save CSV: " + e.getMessage(), true);
		}
	}

	private static String defaultFileName(SessionRecord record)
	{
		final String account = record.getAccount() == null ? "" : record.getAccount().replaceAll("[^A-Za-z0-9_-]+", "_");
		final String time = FILE_TIME.format(Instant.ofEpochMilli(record.getEndTime()).atZone(ZoneId.systemDefault()));
		return "trip-profit-" + (account.isEmpty() ? "" : account + "-") + time + ".csv";
	}

	// ------------------------------------------------------------------ Discord

	public void copyDiscord(SessionRecord record, Feedback feedback)
	{
		final String text = DiscordFormatter.format(record, ZoneId.systemDefault());
		if (setClipboard(new StringSelection(text)))
		{
			feedback.show("Discord message copied. Paste it into any channel.", false);
		}
		else
		{
			feedback.show("Clipboard is busy, try again.", true);
		}
	}

	// ------------------------------------------------------------------ Image

	/**
	 * Draw the summary card and put it on the clipboard. Item icons load asynchronously
	 * in RuneLite, so this waits for them (up to {@link #ICON_TIMEOUT_MS}) before drawing.
	 */
	public void copyImage(SessionRecord record, Feedback feedback)
	{
		final Set<Integer> ids = new LinkedHashSet<>();
		TopItems.topGained(record.getResult(), 5).forEach(l -> ids.add(l.getItemId()));
		TopItems.topUsed(record.getResult(), 5).forEach(l -> ids.add(l.getItemId()));

		final Map<Integer, AsyncBufferedImage> icons = new HashMap<>();
		for (int id : ids)
		{
			icons.put(id, itemManager.getImage(id));
		}

		final AtomicBoolean done = new AtomicBoolean();
		final Runnable finish = () ->
		{
			if (done.compareAndSet(false, true))
			{
				SwingUtilities.invokeLater(() -> paintAndCopy(record, icons, feedback));
			}
		};

		if (icons.isEmpty())
		{
			finish.run();
			return;
		}

		feedback.show("Rendering image...", false);
		final AtomicInteger remaining = new AtomicInteger(icons.size());
		for (AsyncBufferedImage icon : icons.values())
		{
			// onLoaded runs right away (on the client thread) if the icon is already cached
			icon.onLoaded(() ->
			{
				if (remaining.decrementAndGet() == 0)
				{
					finish.run();
				}
			});
		}
		final Timer timeout = new Timer(ICON_TIMEOUT_MS, e -> finish.run());
		timeout.setRepeats(false);
		timeout.start();
	}

	private void paintAndCopy(SessionRecord record, Map<Integer, AsyncBufferedImage> icons, Feedback feedback)
	{
		final BufferedImage image = ImageRenderer.paint(record, icons::get, ZoneId.systemDefault(),
			FontManager.getRunescapeFont(), FontManager.getRunescapeBoldFont());
		if (setClipboard(new ImageTransferable(image)))
		{
			feedback.show("Image copied. Paste it into Discord, Twitter, etc.", false);
		}
		else
		{
			feedback.show("Clipboard is busy, try again.", true);
		}
	}

	// ------------------------------------------------------------------ clipboard

	private static boolean setClipboard(Transferable contents)
	{
		try
		{
			final Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
			clipboard.setContents(contents, null);
			return true;
		}
		catch (IllegalStateException e)
		{
			// Another application has the clipboard open (common on Windows)
			log.debug("Clipboard unavailable", e);
			return false;
		}
	}

	/** Puts an image on the system clipboard (same approach as RuneLite's screenshot plugin). */
	static final class ImageTransferable implements Transferable
	{
		private final Image image;

		ImageTransferable(Image image)
		{
			this.image = image;
		}

		@Override
		public DataFlavor[] getTransferDataFlavors()
		{
			return new DataFlavor[]{DataFlavor.imageFlavor};
		}

		@Override
		public boolean isDataFlavorSupported(DataFlavor flavor)
		{
			return DataFlavor.imageFlavor.equals(flavor);
		}

		@Override
		public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException
		{
			if (!isDataFlavorSupported(flavor))
			{
				throw new UnsupportedFlavorException(flavor);
			}
			return image;
		}
	}
}
