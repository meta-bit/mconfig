package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.mockups.MockConfigFactory;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * entry subscribers are told about their key only, after the layer has been read anew: reading in the listener gives
 * the new value, not the one before (as before 0.9.1, when the comparison looked at the layer before re-reading it).
 */
public class EntryChangeNotificationTest
{
    @Test
    void onlyTheChangedKeyIsTold() throws InterruptedException
        {
        MockConfigFactory factory = new MockConfigFactory();
        Configuration cfg = factory.getConfig("test");
        cfg.put("targetKey", "initial1", ConfigScope.RUNTIME);
        cfg.put("otherKey", "initial2", ConfigScope.RUNTIME);

        LinkedBlockingQueue<String> target = new LinkedBlockingQueue<>();
        LinkedBlockingQueue<String> other = new LinkedBlockingQueue<>();
        cfg.subscribeToUpdates("targetKey", loc -> target.add(cfg.getString("targetKey")));
        cfg.subscribeToUpdates("otherKey", loc -> other.add(cfg.getString("otherKey")));

        for (String value : new String[]{"changed", "changed again"})
            {
            cfg.put("targetKey", value, ConfigScope.RUNTIME);
            factory.ctx.getSourceChangeChecker().checkNow();
            assertEquals(value, target.poll(5, TimeUnit.SECONDS), "told about the change it reads");
            }
        assertNull(other.poll(500, TimeUnit.MILLISECONDS), "otherKey did not change");
        }

    @Test
    void aKeyThatAppearsIsTold() throws InterruptedException
        {
        MockConfigFactory factory = new MockConfigFactory();
        Configuration cfg = factory.getConfig("test");
        LinkedBlockingQueue<String> seen = new LinkedBlockingQueue<>();
        cfg.subscribeToUpdates("newKey", loc -> seen.add(cfg.getString("newKey")));

        cfg.put("newKey", "firstValue", ConfigScope.RUNTIME);
        factory.ctx.getSourceChangeChecker().checkNow();

        assertEquals("firstValue", seen.poll(5, TimeUnit.SECONDS));
        }
}
//___EOF___
