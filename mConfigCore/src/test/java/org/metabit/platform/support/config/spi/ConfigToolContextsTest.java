package org.metabit.platform.support.config.spi;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** MLIB-170 step 10: contexts for formats, schemas and storages used outside a factory. */
class ConfigToolContextsTest
{
    @Test
    void standaloneHasDefaultsForEverything()
        {
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(null, null);
        assertNotNull(ctx.getSettings());
        assertEquals(ConfigFeature.TEST_MODE.getDefaultValue(), ctx.getSettings().getBoolean(ConfigFeature.TEST_MODE), "defaults apply");
        assertSame(ConfigLoggers.none(), ctx.getLogger());
        assertTrue(ctx.getConfigFormats().isEmpty());
        assertNotNull(ctx.getClassLoader());
        assertNotNull(ctx.getSchemaRepository());
        assertNotNull(ctx.getEvents());
        ctx.notifyLocationChanged(null); // nobody to notify; must not fail
        }

    @Test
    void settingsAndLoggerAreThoseGiven()
        {
        FactorySettings settings = FactorySettings.of(Collections.singletonMap(ConfigFeature.COMMENTS_WRITING, true));
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(settings, ConfigLoggers.console());
        assertSame(settings, ctx.getSettings());
        assertTrue(ctx.getSettings().getBoolean(ConfigFeature.COMMENTS_WRITING));
        assertNotSame(ConfigLoggers.none(), ctx.getLogger());
        }

    @Test
    void formatsAreCopiedAndReadOnly()
        {
        ConfigFormatInterface format = (ConfigFormatInterface) Proxy.newProxyInstance(ConfigFormatInterface.class.getClassLoader(),
                new Class<?>[]{ConfigFormatInterface.class}, (p, m, a)->"getFormatID".equals(m.getName()) ? "fake" : null);
        Map<String, ConfigFormatInterface> formats = new HashMap<>();
        formats.put("fake", format);
        ConfigFactoryContext ctx = ConfigToolContexts.builder().formats(formats).build();
        formats.clear();
        assertSame(format, ctx.getConfigFormats().get("fake"), "copied when built");
        assertThrows(UnsupportedOperationException.class, ()->ctx.getConfigFormats().clear());
        }

    @Test
    void eventsRecordedThroughTheContextCanBeRead()
        {
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(null, null);
        ConfigEvent event = ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING).domain(ConfigEvent.Domain.DISCOVERY).kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                .message("test").remediation(ConfigEvent.Remediation.NONE).build();
        ctx.getEvents().add(event);
        assertEquals(1, ctx.getEvents().size());
        assertNotSame(ctx.getEvents(), ConfigToolContexts.standalone(null, null).getEvents(), "each context has its own list");
        }
}
//___EOF___
