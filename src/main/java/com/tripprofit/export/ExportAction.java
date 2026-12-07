package com.tripprofit.export;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Every way a session can leave the plugin. The side panel's button rows and the History
 * right-click menu are both built from this list, so they always offer the same options.
 */
@Getter
@RequiredArgsConstructor
public enum ExportAction
{
	SAVE_CSV(true, "CSV", "Save as CSV...", "Save this session as a CSV spreadsheet file"),
	SAVE_JSON(true, "JSON", "Save as JSON...", "Save this session as a JSON file"),
	SAVE_IMAGE(true, "Image", "Save as image...", "Save the summary card as a PNG image"),
	COPY_CSV(false, "CSV", "Copy as CSV", "Copy CSV text to the clipboard (paste into Excel or Google Sheets)"),
	COPY_JSON(false, "JSON", "Copy as JSON", "Copy JSON text to the clipboard"),
	COPY_IMAGE(false, "Image", "Copy image", "Copy the summary card image to the clipboard"),
	COPY_DISCORD(false, "Discord", "Copy for Discord", "Copy a formatted message to paste into Discord");

	/** True for "save to a file", false for "copy to the clipboard". */
	private final boolean save;
	/** Short label for the panel's button rows, which already say Save / Copy. */
	private final String shortLabel;
	/** Full label for menus. */
	private final String menuLabel;
	private final String tooltip;
}
