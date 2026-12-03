package com.tripprofit;

import com.tripprofit.export.ImageRenderer;
import java.awt.Font;
import java.io.File;
import javax.imageio.ImageIO;

/** Dev helper: renders the share card for the sample session to a PNG (no client needed). */
public class ImagePreview
{
	public static void main(String[] args) throws Exception
	{
		Font regular = Font.createFont(Font.TRUETYPE_FONT, ImagePreview.class.getResourceAsStream("/net/runelite/client/ui/runescape.ttf"));
		Font bold = Font.createFont(Font.TRUETYPE_FONT, ImagePreview.class.getResourceAsStream("/net/runelite/client/ui/runescape_bold.ttf"));
		ImageIO.write(ImageRenderer.paint(ExportTest.sample(), id -> null, ExportTest.UTC, regular, bold), "png", new File(args[0]));
	}
}
