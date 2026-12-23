package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * in test mode, repeated writes go into one layer. Before 0.9.1 every {@code put()} created one more layer at the
 * test location, each hiding the ones below; the in-memory storage then knew only the newest, empty one, so a re-read
 * of the location lost what had been written.
 * <p>
 * Realistic input: a test writing the same key three times at RUNTIME, as a test of a "settings changed" path does.
 */
class TestModeRepeatedWriteTest
{
    @Test
    void repeatedWritesUseOneLayerAndSurviveARereading() throws Exception
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "TESTMODE-REPEATED-WRITE")
                .setTestMode(true)
                .setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100)
                .build())
            {
            LayeredConfiguration cfg = (LayeredConfiguration) factory.getConfig("settings");
            long before = runtimeLayers(cfg);
            LinkedBlockingQueue<String> reread = new LinkedBlockingQueue<>();
            cfg.subscribeToUpdates("mode", loc -> reread.add(cfg.getString("mode")));

            for (String value : new String[]{"one", "two", "three"})
                { cfg.put("mode", value, ConfigScope.RUNTIME); }

            assertEquals(Math.max(before, 1), runtimeLayers(cfg), "one RUNTIME layer, not one per write");
            // the write is found by the change check, the location read anew, and only then the subscriber told
            String seen = reread.poll(10, TimeUnit.SECONDS);
            assertNotNull(seen, "the change check found the write");
            assertEquals("three", cfg.getString("mode"), "the value survives reading the location anew");
            }
        }

    private static long runtimeLayers(LayeredConfiguration cfg)
        {
        long n = 0;
        for (ConfigLayerInterface layer : cfg.layersSnapshot())
            {
            if (layer.getScope() == ConfigScope.RUNTIME)
                { n++; }
            }
        return n;
        }
}
//___EOF___
