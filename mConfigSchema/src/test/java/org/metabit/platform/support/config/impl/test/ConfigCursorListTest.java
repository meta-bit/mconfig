package org.metabit.platform.support.config.impl.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

public class ConfigCursorListTest {

    @Test
    public void testListNavigation() throws ConfigCheckedException {
        ConfigFactory factory = ConfigFactoryBuilder.create("company", "app")
                .setFeature(ConfigFeature.PERMIT_TEST_MODE, true)
                .build();
        // the factory provides a writeable in-memory RUNTIME layer
        Configuration cfg = factory.getConfig("test");

        // Add a list entry
        cfg.put("servers", Arrays.asList("srv1", "srv2", "srv3"), ConfigScope.RUNTIME);
        
        ConfigCursor cursor = cfg.getConfigCursor();
        assertTrue(cursor.moveTo("servers"));
        assertTrue(cursor.isOnList());
        // A list entry is still a leaf node in the main tree
        assertTrue(cursor.isOnLeaf());
        
        assertTrue(cursor.enter());
        
        // Items in list
        assertTrue(cursor.moveNext());
        assertEquals("0", cursor.getCurrentElement().getKey());
        assertEquals("srv1", cursor.getCurrentElement().getValueAsString());
        
        assertTrue(cursor.moveNext());
        assertEquals("1", cursor.getCurrentElement().getKey());
        assertEquals("srv2", cursor.getCurrentElement().getValueAsString());
        
        assertTrue(cursor.moveNext());
        assertEquals("2", cursor.getCurrentElement().getKey());
        assertEquals("srv3", cursor.getCurrentElement().getValueAsString());
        
        assertFalse(cursor.moveNext());
        
        assertTrue(cursor.leave());
        assertEquals("servers", cursor.getCurrentElement().getKey());
        assertTrue(cursor.isOnList());
    }

    @Test
    public void testEnumSetNavigation() throws ConfigCheckedException {
        String schemeJson = "{" +
                "  \"KEY\": \"modes\"," +
                "  \"TYPE\": \"ENUM_SET\"," +
                "  \"PATTERN\": \"A|B|C\"" +
                "}";
        
        ConfigFactory factory = ConfigFactoryBuilder.create("company", "app")
                .setFeature(ConfigFeature.PERMIT_TEST_MODE, true)
                .build();
        factory.addConfigSchema("test", schemeJson);
        // the factory provides a writeable in-memory RUNTIME layer
        Configuration cfg = factory.getConfig("test");

        cfg.put("modes", Arrays.asList("A", "C"), ConfigScope.RUNTIME);
        
        ConfigCursor cursor = cfg.getConfigCursor();
        assertTrue(cursor.moveTo("modes"));
        assertTrue(cursor.isOnList());
        
        assertTrue(cursor.enter());
        
        assertTrue(cursor.moveNext());
        assertEquals(ConfigEntryType.ENUM, cursor.getCurrentElement().getType());
        assertEquals("A", cursor.getCurrentElement().getValueAsString());
        
        assertTrue(cursor.moveNext());
        assertEquals("C", cursor.getCurrentElement().getValueAsString());
        
        assertTrue(cursor.leave());
    }
}
