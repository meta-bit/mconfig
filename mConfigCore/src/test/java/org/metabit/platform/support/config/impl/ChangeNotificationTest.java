package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.mockups.MockConfigFactory;
import org.metabit.platform.support.config.spi.InMemoryLayer;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * location subscribers: a value written at RUNTIME is found by the factory's change check, the layer is read anew, and
 * the subscriber is told afterwards, with the layer's location.
 */
public class ChangeNotificationTest
{
    private static InMemoryLayer runtimeLayer(LayeredConfiguration cfg)
        {
        for (ConfigLayerInterface l : cfg.layersSnapshot())
            {
            if (l instanceof InMemoryLayer)
                { return (InMemoryLayer) l; }
            }
        return null;
        }

    @Test
    void subscriberIsToldAfterTheChange() throws InterruptedException
        {
        MockConfigFactory factory = new MockConfigFactory();
        Configuration cfg = factory.getConfig("test");
        cfg.put("testkey", "initial", ConfigScope.RUNTIME);

        LinkedBlockingQueue<String> seen = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<ConfigLocation> where = new LinkedBlockingQueue<>();
        cfg.subscribeToUpdates(loc ->
            {
            where.add(loc);
            seen.add(cfg.getString("testkey"));
            });

        cfg.put("testkey", "changed", ConfigScope.RUNTIME); // the in-memory storage notes the change
        factory.ctx.getSourceChangeChecker().checkNow();

        assertEquals("changed", seen.poll(5, TimeUnit.SECONDS), "told, and reading in the listener gives the new value");
        assertEquals(runtimeLayer((LayeredConfiguration) cfg).getLocation(), where.poll());
        assertNull(seen.poll(300, TimeUnit.MILLISECONDS), "told once");
        }

    @Test
    void nothingChangedNothingTold() throws InterruptedException
        {
        MockConfigFactory factory = new MockConfigFactory();
        Configuration cfg = factory.getConfig("test");
        cfg.put("testkey", "initial", ConfigScope.RUNTIME);
        factory.ctx.getSourceChangeChecker().checkNow(); // the write before subscribing is not news
        LinkedBlockingQueue<ConfigLocation> where = new LinkedBlockingQueue<>();
        cfg.subscribeToUpdates(where::add);

        cfg.put("testkey", "initial", ConfigScope.RUNTIME); // the same value again
        factory.ctx.getSourceChangeChecker().checkNow();

        assertNull(where.poll(500, TimeUnit.MILLISECONDS), "the value is what it was: no notification");
        }

    @Test
    void unsubscribedIsNotTold() throws InterruptedException
        {
        MockConfigFactory factory = new MockConfigFactory();
        Configuration cfg = factory.getConfig("test");
        LinkedBlockingQueue<ConfigLocation> where = new LinkedBlockingQueue<>();
        Consumer<ConfigLocation> listener = where::add;
        cfg.subscribeToUpdates(listener);
        cfg.unsubscribeFromUpdates(listener);

        cfg.put("testkey", "value", ConfigScope.RUNTIME);
        factory.ctx.getSourceChangeChecker().checkNow();

        assertNull(where.poll(500, TimeUnit.MILLISECONDS), "Notification should NOT be received after unsubscribe");
        }
}
//___EOF___
