package com.tripprofit.export;

import com.google.gson.Gson;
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
import java.io.OutputStream;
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
import java.util.function.Consumer;
import javax.imageio.ImageIO;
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
 * Carries out every {@link ExportAction}. Called on the EDT; each action reports back through
 * {@link Feedback} so the panel can show "Copied to clipboard" etc. in its status line.
 *
 * <p>File access goes through RuneLite's {@link Filepath} (required for Plugin Hub plugins):
 * save locations come from a {@link Filepath.Chooser}, so the plugin only ever writes where the
 * user explicitly chose to save.</p>
 */
@Slf4j
@Singleton
public class ExportService
{
	public interface Feedback
	{
		void show(String message, boolean error);
	}

	/** Writes the chosen file. */
	private interface ContentWriter
	{
		void write(Filepath file) throws IOException;
	}

	/** How long to wait for item icons before drawing the image anyway. */
	private static final int ICON_TIMEOUT_MS = 2000;
	private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

	private final ItemManager itemManager;
	private final Gson gson;
	/** Folder of the last save, so the next save dialog opens there. */
	private Filepath lastDirectory;

	@Inject
	ExportService(ItemManager itemManager, Gson gson)
	{
		this.itemManager = itemManager;
		this.gson = gson;
	}

	public void export(Component parent, SessionRecord record, ExportAction action, Feedback feedback)
	{
		final ZoneId zone = ZoneId.systemDefault();
		switch (action)
		{
			case SAVE_CSV:
				// UTF-8 with a BOM so Excel doesn't mangle any non-ASCII names
				saveFile(parent, defaultFileName(record, "csv"), "CSV spreadsheet (*.csv)", "csv", feedback,
					file -> file.write("\uFEFF" + CsvExporter.toCsv(record, zone)));
				break;
			case SAVE_JSON:
				saveFile(parent, defaultFileName(record, "json"), "JSON file (*.json)", "json", feedback,
					file -> file.write(JsonExporter.toJson(record, zone, gson)));
				break;
			case SAVE_IMAGE:
				saveImage(parent, record, feedback);
				break;
			case COPY_CSV:
				copyText(CsvExporter.toCsv(record, zone), "CSV copied. Paste it into Excel or Google Sheets.", feedback);
				break;
			case COPY_JSON:
				copyText(JsonExporter.toJson(record, zone, gson), "JSON copied to the clipboard.", feedback);
				break;
			case COPY_IMAGE:
				renderImage(record, feedback, image ->
				{
					if (setClipboard(new ImageTransferable(image)))
					{
						feedback.show("Image copied. Paste it into Discord, Twitter, etc.", false);
					}
					else
					{
						feedback.show("Clipboard is busy, try again.", true);
					}
				});
				break;
			case COPY_DISCORD:
				copyText(DiscordFormatter.format(record, zone), "Discord message copied. Paste it into any channel.", feedback);
				break;
		}
	}

	/**
	 * Export several sessions at once (History multi-select). Only CSV and JSON make sense
	 * for a batch; other actions are ignored.
	 */
	public void exportMany(Component parent, List<SessionRecord> records, ExportAction action, Feedback feedback)
	{
		if (records.isEmpty())
		{
			feedback.show("Select at least one session first.", true);
			return;
		}
		final ZoneId zone = ZoneId.systemDefault();
		final String name = defaultFileName(records);
		final String count = records.size() + (records.size() == 1 ? " session" : " sessions");
		switch (action)
		{
			case SAVE_CSV:
				saveFile(parent, name + ".csv", "CSV spreadsheet (*.csv)", "csv", feedback,
					file -> file.write("\uFEFF" + CsvExporter.toCsv(records, zone)));
				break;
			case SAVE_JSON:
				saveFile(parent, name + ".json", "JSON file (*.json)", "json", feedback,
					file -> file.write(JsonExporter.toJson(records, zone, gson)));
				break;
			case COPY_CSV:
				copyText(CsvExporter.toCsv(records, zone), count + " copied as CSV.", feedback);
				break;
			case COPY_JSON:
				copyText(JsonExporter.toJson(records, zone, gson), count + " copied as JSON.", feedback);
				break;
			default:
				log.debug("{} is not available for multiple sessions", action);
				break;
		}
	}

	// ------------------------------------------------------------------ files

	/**
	 * Ask where to save (always a fresh, single-use chooser) and confirm overwriting.
	 *
	 * @return the chosen file, or null if the user cancelled
	 */
	private Filepath chooseFile(Component parent, String fileName, String filterName, String extension)
	{
		final Filepath.Chooser chooser = new Filepath.Chooser()
			.setIsSave()
			.setAcceptsFiles()
			.setDialogTitle("Save Trip Profit session")
			.addExtensionFilter(filterName, extension)
			.setDefaultExtension(extension);
		if (lastDirectory != null)
		{
			chooser.setCurrentDirectory(lastDirectory); // must come before setFileName
		}
		chooser.setFileName(fileName);

		final List<Filepath> selected = chooser.showDialog(parent);
		if (selected == null || selected.isEmpty())
		{
			return null;
		}

		final Filepath file = selected.get(0);
		if (file.exists() && JOptionPane.showConfirmDialog(parent, file.getFileName() + " already exists. Replace it?",
			"Trip Profit", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
		{
			return null;
		}
		if (!file.isRoot())
		{
			lastDirectory = file.getParent();
		}
		return file;
	}

	private void saveFile(Component parent, String fileName, String filterName, String extension,
		Feedback feedback, ContentWriter writer)
	{
		final Filepath file = chooseFile(parent, fileName, filterName, extension);
		if (file != null)
		{
			write(file, writer, feedback);
		}
	}

	private void saveImage(Component parent, SessionRecord record, Feedback feedback)
	{
		// Pick the file first, then render (rendering may wait briefly for item icons)
		final Filepath file = chooseFile(parent, defaultFileName(record, "png"), "PNG image (*.png)", "png");
		if (file == null)
		{
			return;
		}
		renderImage(record, feedback, image -> write(file, f ->
		{
			try (OutputStream out = f.openOutputStream())
			{
				ImageIO.write(image, "png", out);
			}
		}, feedback));
	}

	private void write(Filepath file, ContentWriter writer, Feedback feedback)
	{
		try
		{
			writer.write(file);
			log.debug("Saved {}", file);
			feedback.show("Saved " + file.getFileName(), false);
		}
		catch (IOException e)
		{
			log.warn("Export to {} failed", file, e);
			feedback.show("Couldn't save " + file.getFileName() + ": " + e.getMessage(), true);
		}
	}

	/** "trip-profit-5-sessions-20261207-1603", dated by the newest session's end. */
	private static String defaultFileName(List<SessionRecord> records)
	{
		long newest = 0;
		for (SessionRecord r : records)
		{
			newest = Math.max(newest, r.getEndTime());
		}
		return "trip-profit-" + records.size() + "-sessions-"
			+ FILE_TIME.format(Instant.ofEpochMilli(newest).atZone(ZoneId.systemDefault()));
	}

	private static String defaultFileName(SessionRecord record, String extension)
	{
		// Named sessions use the name in the file name, others the account
		final String label = record.hasName() ? record.getName() : record.getAccount();
		final String safe = label == null ? "" : label.replaceAll("[^A-Za-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
		final String time = FILE_TIME.format(Instant.ofEpochMilli(record.getEndTime()).atZone(ZoneId.systemDefault()));
		return "trip-profit-" + (safe.isEmpty() ? "" : safe + "-") + time + "." + extension;
	}

	// ------------------------------------------------------------------ image

	/**
	 * Draw the summary card, then hand it to {@code onReady} on the EDT. Item icons load
	 * asynchronously in RuneLite, so this waits for them (up to {@link #ICON_TIMEOUT_MS}) first.
	 */
	private void renderImage(SessionRecord record, Feedback feedback, Consumer<BufferedImage> onReady)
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
				SwingUtilities.invokeLater(() -> onReady.accept(ImageRenderer.paint(record, icons::get,
					ZoneId.systemDefault(), FontManager.getRunescapeFont(), FontManager.getRunescapeBoldFont())));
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

	// ------------------------------------------------------------------ clipboard

	private static void copyText(String text, String successMessage, Feedback feedback)
	{
		if (setClipboard(new StringSelection(text)))
		{
			feedback.show(successMessage, false);
		}
		else
		{
			feedback.show("Clipboard is busy, try again.", true);
		}
	}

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
