package com.tripprofit.kills;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Draws a game model into a small icon: a flat-shaded, painter's-algorithm render (the same
 * idea the game's own renderer uses), seen slightly from the side so it reads as 3D.
 *
 * <p>Takes plain arrays rather than RuneLite's {@code Model}, so it has no client dependency
 * and can be unit-tested; {@link NpcIconService} extracts the arrays from the game model.</p>
 *
 * <p>Model space follows the game: x to the side, y <i>down</i> (taller parts have more
 * negative y), z depth. NPCs face the camera by default, which looks along +z.</p>
 */
public final class ModelRasterizer
{
	/** Draw at this multiple and scale down, for smooth edges. */
	private static final int SUPERSAMPLE = 4;
	private static final int PAD = 2;

	private ModelRasterizer()
	{
	}

	/**
	 * @param faceRgb  colour of each face as 0xRRGGBB, or -1 to skip the face (hidden/invisible)
	 * @param faceAlpha opacity per face 0-255, or null for fully opaque
	 * @param yawDegrees how far to turn the model so it isn't seen dead-on
	 */
	public static BufferedImage render(float[] vx, float[] vy, float[] vz,
		int[] f1, int[] f2, int[] f3, int[] faceRgb, int[] faceAlpha,
		int width, int height, double yawDegrees)
	{
		final BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		final int faces = Math.min(f1.length, Math.min(f2.length, Math.min(f3.length, faceRgb.length)));
		if (vx.length == 0 || faces == 0)
		{
			return out;
		}

		// Turn the model around the vertical axis
		final double yaw = Math.toRadians(yawDegrees);
		final double cos = Math.cos(yaw);
		final double sin = Math.sin(yaw);
		final int n = vx.length;
		final double[] sx = new double[n];
		final double[] sy = new double[n];
		final double[] sz = new double[n];
		for (int i = 0; i < n; i++)
		{
			sx[i] = vx[i] * cos + vz[i] * sin;
			sz[i] = -vx[i] * sin + vz[i] * cos;
			sy[i] = vy[i];
		}

		// Fit the visible faces into the icon, keeping proportions
		double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		boolean any = false;
		for (int f = 0; f < faces; f++)
		{
			if (faceRgb[f] < 0)
			{
				continue;
			}
			for (int v : new int[]{f1[f], f2[f], f3[f]})
			{
				if (v < 0 || v >= n)
				{
					continue;
				}
				minX = Math.min(minX, sx[v]);
				maxX = Math.max(maxX, sx[v]);
				minY = Math.min(minY, sy[v]);
				maxY = Math.max(maxY, sy[v]);
				any = true;
			}
		}
		if (!any)
		{
			return out;
		}
		final int w = width * SUPERSAMPLE;
		final int h = height * SUPERSAMPLE;
		final int pad = PAD * SUPERSAMPLE;
		final double spanX = Math.max(1e-6, maxX - minX);
		final double spanY = Math.max(1e-6, maxY - minY);
		final double scale = Math.min((w - 2.0 * pad) / spanX, (h - 2.0 * pad) / spanY);
		final double offX = (w - spanX * scale) / 2 - minX * scale;
		final double offY = (h - spanY * scale) / 2 - minY * scale;

		// Painter's algorithm: farthest faces first (the camera looks along +z)
		final Integer[] order = new Integer[faces];
		final double[] depth = new double[faces];
		for (int f = 0; f < faces; f++)
		{
			order[f] = f;
			if (valid(f1[f], n) && valid(f2[f], n) && valid(f3[f], n))
			{
				depth[f] = sz[f1[f]] + sz[f2[f]] + sz[f3[f]];
			}
		}
		Arrays.sort(order, (a, b) -> Double.compare(depth[b], depth[a]));

		final BufferedImage big = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		final Graphics2D g = big.createGraphics();
		try
		{
			// Faces are drawn without antialiasing (it causes seams between them); smoothing
			// comes from the supersampled downscale instead
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
			final int[] xs = new int[3];
			final int[] ys = new int[3];
			for (int f : order)
			{
				if (faceRgb[f] < 0 || !valid(f1[f], n) || !valid(f2[f], n) || !valid(f3[f], n))
				{
					continue;
				}
				final int alpha = faceAlpha == null ? 255 : faceAlpha[f];
				if (alpha <= 8)
				{
					continue;
				}
				xs[0] = (int) Math.round(sx[f1[f]] * scale + offX);
				xs[1] = (int) Math.round(sx[f2[f]] * scale + offX);
				xs[2] = (int) Math.round(sx[f3[f]] * scale + offX);
				ys[0] = (int) Math.round(sy[f1[f]] * scale + offY);
				ys[1] = (int) Math.round(sy[f2[f]] * scale + offY);
				ys[2] = (int) Math.round(sy[f3[f]] * scale + offY);
				g.setColor(new Color((alpha << 24) | (faceRgb[f] & 0xFFFFFF), true));
				final Polygon p = new Polygon(xs, ys, 3);
				g.fillPolygon(p);
				g.drawPolygon(p); // closes hairline gaps between neighbouring faces
			}
		}
		finally
		{
			g.dispose();
		}

		final Graphics2D o = out.createGraphics();
		try
		{
			o.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			o.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			// Downscale in two halving steps: plain bilinear straight from 4x leaves jagged edges
			final BufferedImage half = scaled(big, w / 2, h / 2);
			o.drawImage(half, 0, 0, width, height, null);
		}
		finally
		{
			o.dispose();
		}
		return out;
	}

	/**
	 * The game's packed 16-bit HSL colour (6 bits hue, 3 saturation, 7 lightness) to RGB,
	 * with the same small offsets the game applies when building its palette.
	 */
	public static int hslToRgb(int hsl)
	{
		final double hue = ((hsl >> 10) & 63) / 64.0 + 0.0078125;
		final double sat = ((hsl >> 7) & 7) / 8.0 + 0.0625;
		final double lum = (hsl & 127) / 128.0;

		double r = lum;
		double g = lum;
		double b = lum;
		if (sat != 0)
		{
			final double q = lum < 0.5 ? lum * (1 + sat) : lum + sat - lum * sat;
			final double p = 2 * lum - q;
			r = hueToRgb(p, q, hue + 1.0 / 3);
			g = hueToRgb(p, q, hue);
			b = hueToRgb(p, q, hue - 1.0 / 3);
		}
		// The game brightens its palette slightly (brightness setting); 0.8 matches the default look
		final int ri = (int) (Math.pow(r, 0.8) * 255);
		final int gi = (int) (Math.pow(g, 0.8) * 255);
		final int bi = (int) (Math.pow(b, 0.8) * 255);
		return (clamp(ri) << 16) | (clamp(gi) << 8) | clamp(bi);
	}

	private static double hueToRgb(double p, double q, double t)
	{
		if (t < 0)
		{
			t += 1;
		}
		if (t > 1)
		{
			t -= 1;
		}
		if (t < 1.0 / 6)
		{
			return p + (q - p) * 6 * t;
		}
		if (t < 0.5)
		{
			return q;
		}
		if (t < 2.0 / 3)
		{
			return p + (q - p) * (2.0 / 3 - t) * 6;
		}
		return p;
	}

	private static BufferedImage scaled(BufferedImage src, int w, int h)
	{
		final BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		final Graphics2D g = dst.createGraphics();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(src, 0, 0, w, h, null);
		}
		finally
		{
			g.dispose();
		}
		return dst;
	}

	private static boolean valid(int v, int n)
	{
		return v >= 0 && v < n;
	}

	private static int clamp(int c)
	{
		return Math.max(0, Math.min(255, c));
	}
}
