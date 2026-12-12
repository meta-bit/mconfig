package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-93: an application on the module path, outside mConfig's friend list, can use the public API, and does not
 * see the internal packages. This test module is a named JPMS module that is not a qualified-export target.
 */
class JpmsConsumerTest
{
    private Path userDir;

    @BeforeEach
    void setUp() throws IOException
        { userDir = Files.createTempDirectory("mconfig-jpms-user"); }

    @AfterEach
    void tearDown() throws IOException
        {
        if (userDir == null || !Files.exists(userDir)) return;
        try (Stream<Path> paths = Files.walk(userDir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    @Test
    void runsAsNamedModuleAndInternalsAreHidden()
        {
        Module me = getClass().getModule();
        assertTrue(me.isNamed(), "this test must run on the module path to mean anything");
        Module core = ConfigFactory.class.getModule();
        assertTrue(core.isNamed());
        assertTrue(core.isExported("org.metabit.platform.support.config", me));
        assertTrue(core.isExported("org.metabit.platform.support.config.interfaces", me));
        assertTrue(core.isExported("org.metabit.platform.support.config.spi", me));
        // usable from outside, not only declared
        assertFalse(org.metabit.platform.support.config.spi.LogSafe.text("a\nb").contains("\n"));
        // hidden already: internal packages no other module uses
        assertFalse(core.isExported("org.metabit.platform.support.config.schema.impl", me));
        assertFalse(core.isExported("org.metabit.platform.support.config.impl.util", me));
        Module util = org.metabit.platform.support.config.util.ConfigUtil.class.getModule();
        assertFalse(util.isExported("org.metabit.platform.support.config.util.impl", me));
        // End state (MLIB-93, before 0.9.0): impl, impl.entry, impl.logging, source.core hidden as well, once
        // mConfig's own modules use only the public SPI. Add those assertions then.
        }

    @Test
    void publicApiWorksOnTheModulePath() throws Exception
        {
        Files.write(userDir.resolve("app.json"), List.of("{\"server\": {\"port\": 8080}}"), StandardCharsets.UTF_8);
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "JPMS_CONSUMER_TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .build())
            {
            Configuration cfg = factory.getConfig("app");
            assertEquals(8080, cfg.getInteger("server/port"));

            // ConfigEventList's methods are declared in an internal superclass
            int events = 0;
            for (ConfigEvent event : factory.getEvents())
                { assertNotNull(event.getKind()); events++; }
            assertTrue(events >= 0);
            assertNotNull(cfg.getEvents());

            for (ConfigLocation location : factory.getSearchList())
                { assertNotNull(location.toLocationString()); }

            List<ConfigEntry> trace = cfg.getEntryTrace("server/port");
            assertFalse(trace.isEmpty());
            assertEquals("/server/port", trace.get(0).getURI().getFragment());
            assertNotNull(cfg.findWriteTarget("server/port", ConfigScope.USER));
            }
        }
}
//___EOF___
