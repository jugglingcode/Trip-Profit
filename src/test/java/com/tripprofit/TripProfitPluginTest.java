package com.tripprofit;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Launches a development RuneLite client with this plugin side-loaded.
 * Run via "./gradlew run" or directly from your IDE.
 */
public class TripProfitPluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(TripProfitPlugin.class);
		RuneLite.main(args);
	}
}
