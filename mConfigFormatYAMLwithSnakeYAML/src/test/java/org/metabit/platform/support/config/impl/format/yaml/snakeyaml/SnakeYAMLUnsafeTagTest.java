package org.metabit.platform.support.config.impl.format.yaml.snakeyaml;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEntry;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.ConfigParseException;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigLoggers;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * YAML content must never instantiate classes through tags (CodeQL "unsafe deserialization", MLIB-138).
 * The format composes nodes and uses SnakeYAML's SafeConstructor; these documents are the usual attack payloads,
 * plus a canary class that counts its constructions.
 */
class SnakeYAMLUnsafeTagTest
{
    private static final String CANARY = "!!"+Canary.class.getName();

    /** public, with public constructors, so that an unsafe constructor could build it. */
    public static class Canary
    {
        static final AtomicInteger CONSTRUCTED = new AtomicInteger();

        public Canary() { CONSTRUCTED.incrementAndGet(); }
        public Canary(String s) { CONSTRUCTED.incrementAndGet(); }
    }

    @BeforeEach
    void reset()
        {
        Canary.CONSTRUCTED.set(0);
        }

    /**
     * SnakeYAML 2 refuses global tags while composing (its default TagInspector), so such content is a parse error,
     * reported like any other, and the layer is skipped. Nothing is constructed.
     */
    @Test
    void globalTagsAreRefusedAndConstructNothing()
        {
        assertRefused("key: "+CANARY+" \"boom\"\n");
        assertRefused("key: "+CANARY+" [\"boom\"]\n");
        assertRefused("key: "+CANARY+" {}\n");
        assertRefused(CANARY+" [\"boom\"]\n");
        assertEquals(0, Canary.CONSTRUCTED.get());
        }

    /** the classic gadget chain; nothing listens on 127.0.0.1:9. */
    @Test
    void scriptEngineGadgetIsRefused()
        {
        assertRefused("x: !!javax.script.ScriptEngineManager [!!java.net.URLClassLoader [[!!java.net.URL [\"http://127.0.0.1:9/\"]]]]\n");
        assertRefused("!!javax.script.ScriptEngineManager [!!java.net.URLClassLoader [[!!java.net.URL [\"http://127.0.0.1:9/\"]]]]\n");
        assertEquals(0, Canary.CONSTRUCTED.get());
        }

    /** standard tags stay usable: they map to plain values. */
    @Test
    void standardTagsStillWork() throws Exception
        {
        ConfigLayerInterface layer = read("port: !!int \"8080\"\nname: !!str 42\n");
        ConfigEntry port = layer.getEntry("port");
        assertNotNull(port);
        assertEquals("8080", port.getValueAsString());
        assertEquals("42", layer.getEntry("name").getValueAsString());
        }

    private static void assertRefused(String yaml)
        {
        ConfigParseException e = assertThrows(ConfigParseException.class, ()->read(yaml));
        assertFalse(e.getMessage().contains("boom"), "content stays out of the message: "+e.getMessage());
        }

    private static ConfigLayerInterface read(String yaml) throws ConfigParseException
        {
        YAMLwithSnakeYAMLFormat format = new YAMLwithSnakeYAMLFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format.readStream(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), mock(ConfigStorageLocation.class));
        }
}
//___EOF___
