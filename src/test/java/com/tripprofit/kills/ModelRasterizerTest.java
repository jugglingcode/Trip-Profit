package com.tripprofit.kills;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.awt.image.BufferedImage;
import org.junit.Test;

public class ModelRasterizerTest
{
	/** A 4-sided pyramid, apex up (negative y), like a tiny game model. */
	static final float[] X = {-50, 50, 50, -50, 0};
	static final float[] Y = {0, 0, 0, 0, -120};
	static final float[] Z = {-50, -50, 50, 50, 0};
	static final int[] F1 = {0, 1, 2, 3, 0, 0};
	static final int[] F2 = {1, 2, 3, 0, 2, 3};
	static final int[] F3 = {4, 4, 4, 4, 1, 2};

	@Test
	public void drawsTheModelInsideTheIcon()
	{
		final int[] rgb = {0xC03030, 0x30C030, 0x3030C0, 0xC0C030, 0x808080, 0x808080};
		final BufferedImage img = ModelRasterizer.render(X, Y, Z, F1, F2, F3, rgb, null, 36, 32, 30);
		assertEquals(36, img.getWidth());
		assertEquals(32, img.getHeight());

		int opaque = 0;
		for (int y = 0; y < 32; y++)
		{
			for (int x = 0; x < 36; x++)
			{
				if ((img.getRGB(x, y) >>> 24) > 200)
				{
					opaque++;
				}
			}
		}
		assertTrue("pyramid should cover a good part of the icon, got " + opaque, opaque > 250);
		assertEquals("corners stay transparent", 0, img.getRGB(0, 0) >>> 24);
	}

	@Test
	public void hiddenFacesAreSkipped()
	{
		final int[] hidden = {-1, -1, -1, -1, -1, -1};
		final BufferedImage img = ModelRasterizer.render(X, Y, Z, F1, F2, F3, hidden, null, 36, 32, 30);
		for (int y = 0; y < 32; y++)
		{
			for (int x = 0; x < 36; x++)
			{
				assertEquals(0, img.getRGB(x, y) >>> 24);
			}
		}
	}

	@Test
	public void gameColoursConvert()
	{
		// Lightness 0 is black; full lightness with no saturation is (near) white
		assertEquals(0x000000, ModelRasterizer.hslToRgb(0));
		final int white = ModelRasterizer.hslToRgb(127);
		assertTrue(((white >> 16) & 255) > 240 && (white & 255) > 240);
		// Hue 0, full saturation, mid lightness is reddish
		final int red = ModelRasterizer.hslToRgb((0 << 10) | (7 << 7) | 64);
		assertTrue(((red >> 16) & 255) > ((red >> 8) & 255) && ((red >> 16) & 255) > (red & 255));
	}
}
