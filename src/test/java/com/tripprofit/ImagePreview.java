package com.tripprofit;

import com.tripprofit.export.ImageRenderer;
import java.awt.Font;
import javax.imageio.ImageIO;

/**
 * Dev helper: renders the share card for the sample session as PNG to stdout, no client needed.
 * Usage: java ... com.tripprofit.ImagePreview > card.png
 */
public class ImagePreview
{
	public static void main(String[] args) throws Exception
	{
		Font regular = Font.createFont(Font.TRUETYPE_FONT, ImagePreview.class.getResourceAsStream("/net/runelite/client/ui/runescape.ttf"));
		Font bold = Font.createFont(Font.TRUETYPE_FONT, ImagePreview.class.getResourceAsStream("/net/runelite/client/ui/runescape_bold.ttf"));
		ImageIO.write(ImageRenderer.paint(ExportTest.sample(), id -> null, ExportTest.UTC, regular, bold), "png", System.out);
	}
}
