package org.metabit.testing.platform.support.config.test;

import org.metabit.platform.support.config.impl.source.filesystem.FilesystemConfigSchemaProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigToolContexts;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a schema file nested too deeply (outside data, e.g. in a schema directory) is refused like any other broken schema
 * file: the other schema files load, and no {@link StackOverflowError} reaches the caller. Runs on a thread with the
 * default stack size.
 */
class SchemaFileDepthTest
{
    @Test
    @SuppressWarnings("deprecation") // ALLOW_LOCAL_SCHEMA_OVERRIDE
    void deepSchemaFileIsRefusedAndTheOthersLoad(@TempDir Path tmp) throws Exception
        {
        Path dir = Files.createDirectories(tmp.resolve("acme").resolve("shop"));
        Files.write(dir.resolve("good.mconfig-schema.json"), "[{\"KEY\":\"port\",\"TYPE\":\"NUMBER\"}]".getBytes(StandardCharsets.UTF_8));
        StringBuilder deep = new StringBuilder("[{\"KEY\":\"port\",\"TYPE\":\"NUMBER\",\"x-deep\":");
        for (int i = 0; i < 5000; i++)
            { deep.append('['); }
        for (int i = 0; i < 5000; i++)
            { deep.append(']'); }
        deep.append("}]");
        Files.write(dir.resolve("deep.mconfig-schema.json"), deep.toString().getBytes(StandardCharsets.UTF_8));

        Map<ConfigFeature, Object> settings = new HashMap<>();
        settings.put(ConfigFeature.ALLOW_LOCAL_SCHEMA_OVERRIDE, true);
        settings.put(ConfigFeature.LOCAL_SCHEMA_DIRECTORY, tmp.toString());
        settings.put(ConfigFeature.COMPANY_NAME, "acme");
        settings.put(ConfigFeature.APPLICATION_NAME, "shop");
        ConfigFactoryContext ctx = ConfigToolContexts.standalone(FactorySettings.of(settings), null);

        AtomicReference<Object> result = new AtomicReference<>();
        Thread t = new Thread(null, ()->
            {
            try
                { result.set(new FilesystemConfigSchemaProvider().discoverSchemas(ctx)); }
            catch (Throwable e)
                { result.set(e); }
            }, "schema-depth", 0);
        t.start();
        t.join();

        assertFalse(result.get() instanceof Throwable, String.valueOf(result.get()));
        @SuppressWarnings("unchecked")
        Map<String, ConfigSchema> schemas = (Map<String, ConfigSchema>) result.get();
        assertTrue(schemas.containsKey("good"), schemas.keySet().toString());
        assertFalse(schemas.containsKey("deep"), schemas.keySet().toString());
        }
}
//___EOF___
