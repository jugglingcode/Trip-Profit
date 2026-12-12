package com.tripprofit.kills;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.util.AsyncBufferedImage;

/**
 * Small pictures of monsters for the kill list, drawn from the monster's own 3D model in the
 * game cache. Nothing is downloaded.
 *
 * <p>Works like RuneLite's item icons: {@link #getIcon} returns an {@link AsyncBufferedImage}
 * straight away (safe on the Swing thread) and fills it in on the client thread, where the
 * model data can be loaded. Icons are cached per NPC id for the session.</p>
 */
@Slf4j
@Singleton
public class NpcIconService
{
	public static final int WIDTH = 36;
	public static final int HEIGHT = 32;
	/** Turn monsters a little so they read as 3D rather than a flat front view. */
	private static final double YAW_DEGREES = 30;
	/** Give up if the model data still isn't available after this many client ticks. */
	private static final int MAX_ATTEMPTS = 10;

	private final Client client;
	private final ClientThread clientThread;
	private final Map<Integer, AsyncBufferedImage> cache = new ConcurrentHashMap<>();

	@Inject
	NpcIconService(Client client, ClientThread clientThread)
	{
		this.client = client;
		this.clientThread = clientThread;
	}

	/** Any thread. The image is blank until the model has been drawn; use {@code addTo(label)}. */
	public AsyncBufferedImage getIcon(int npcId)
	{
		return cache.computeIfAbsent(npcId, id ->
		{
			final AsyncBufferedImage img = new AsyncBufferedImage(clientThread, WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
			final int[] attempts = {0};
			// invokeLater with a BooleanSupplier re-runs it next tick until it returns true
			clientThread.invokeLater(() ->
			{
				final BufferedImage drawn = draw(id);
				if (drawn == null && ++attempts[0] < MAX_ATTEMPTS)
				{
					return false; // model data not ready yet; try again next tick
				}
				if (drawn != null)
				{
					final Graphics2D g = img.createGraphics();
					g.drawImage(drawn, 0, 0, null);
					g.dispose();
				}
				img.loaded();
				return true;
			});
			return img;
		});
	}

	public void clear()
	{
		cache.clear();
	}

	/** Client thread. Null if the model can't be loaded (yet). */
	private BufferedImage draw(int npcId)
	{
		if (npcId < 0)
		{
			return null;
		}
		NPCComposition npc = client.getNpcDefinition(npcId);
		if (npc == null)
		{
			return null;
		}
		if (npc.getConfigs() != null)
		{
			final NPCComposition transformed = npc.transform();
			if (transformed != null)
			{
				npc = transformed;
			}
		}

		final int[] modelIds = npc.getModels();
		if (modelIds == null || modelIds.length == 0)
		{
			return null;
		}
		final ModelData[] parts = new ModelData[modelIds.length];
		for (int i = 0; i < modelIds.length; i++)
		{
			parts[i] = client.loadModelData(modelIds[i]);
			if (parts[i] == null)
			{
				return null;
			}
		}

		// Copy the colours before recolouring so the cached model data isn't changed
		ModelData data = (parts.length == 1 ? parts[0] : client.mergeModels(parts)).cloneColors();
		final short[] from = npc.getColorToReplace();
		final short[] to = npc.getColorToReplaceWith();
		if (from != null && to != null)
		{
			for (int i = 0; i < Math.min(from.length, to.length); i++)
			{
				data = data.recolor(from[i], to[i]);
			}
		}

		final Model model = data.light();
		if (model == null)
		{
			return null;
		}
		return rasterize(model, npc.getWidthScale(), npc.getHeightScale());
	}

	private static BufferedImage rasterize(Model model, int widthScale, int heightScale)
	{
		final int n = model.getVerticesCount();
		final float sxz = widthScale > 0 ? widthScale / 128f : 1f;
		final float sy = heightScale > 0 ? heightScale / 128f : 1f;
		final float[] vx = new float[n];
		final float[] vy = new float[n];
		final float[] vz = new float[n];
		final float[] mx = model.getVerticesX();
		final float[] my = model.getVerticesY();
		final float[] mz = model.getVerticesZ();
		for (int i = 0; i < n; i++)
		{
			vx[i] = mx[i] * sxz;
			vy[i] = my[i] * sy;
			vz[i] = mz[i] * sxz;
		}

		final int faces = model.getFaceCount();
		final int[] c1 = model.getFaceColors1();
		final int[] c2 = model.getFaceColors2();
		final int[] c3 = model.getFaceColors3();
		final short[] textures = model.getFaceTextures();
		final byte[] transparencies = model.getFaceTransparencies();
		final int[] rgb = new int[faces];
		final int[] alpha = new int[faces];
		for (int f = 0; f < faces; f++)
		{
			alpha[f] = transparencies == null ? 255 : 255 - (transparencies[f] & 0xFF);
			if (c3[f] == -2)
			{
				rgb[f] = -1; // hidden face
			}
			else if (textures != null && textures[f] != -1)
			{
				// Textured faces only carry lighting here; draw them as a neutral shade
				final int light = Math.max(0, Math.min(127, c1[f] & 127));
				rgb[f] = ModelRasterizer.hslToRgb((5 << 10) | (1 << 7) | light);
			}
			else if (c3[f] == -1)
			{
				rgb[f] = ModelRasterizer.hslToRgb(c1[f]); // flat-shaded face
			}
			else
			{
				rgb[f] = average(ModelRasterizer.hslToRgb(c1[f]), ModelRasterizer.hslToRgb(c2[f]),
					ModelRasterizer.hslToRgb(c3[f]));
			}
		}

		return ModelRasterizer.render(vx, vy, vz, model.getFaceIndices1(), model.getFaceIndices2(),
			model.getFaceIndices3(), rgb, alpha, WIDTH, HEIGHT, YAW_DEGREES);
	}

	private static int average(int a, int b, int c)
	{
		final int r = (((a >> 16) & 255) + ((b >> 16) & 255) + ((c >> 16) & 255)) / 3;
		final int g = (((a >> 8) & 255) + ((b >> 8) & 255) + ((c >> 8) & 255)) / 3;
		final int bl = ((a & 255) + (b & 255) + (c & 255)) / 3;
		return (r << 16) | (g << 8) | bl;
	}
}
