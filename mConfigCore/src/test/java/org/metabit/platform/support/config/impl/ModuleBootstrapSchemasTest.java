package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A module's bootstrap schema that can't be used is reported, naming module and resource (MLIB-183). The success
 * path needs a schema parser (mConfigSchema); it is tested in the Vault and AWS modules.
 */
class ModuleBootstrapSchemasTest
{
    private static final ConfigFeatureInterface NAME = new ConfigFeatureBase("BSTEST_BOOTSTRAP_CONFIG_NAME", ConfigFeature.ValueType.STRING, "bstest");

    @Test
    void missingResourceIsReported()
        {
        List<String> warnings = register("/META-INF/mconfig/no-such-module.mconfig-schema.json");
        assertEquals(1, warnings.size(), warnings.toString());
        String w = warnings.get(0);
        assertTrue(w.contains("module bstest-module"), w);
        assertTrue(w.contains("/META-INF/mconfig/no-such-module.mconfig-schema.json"), w);
        assertTrue(w.contains("missing"), w);
        }

    @Test
    void resourceThatCannotBeParsedIsReported()
        {
        // core alone has no schema parser: the resource is found, but can't be turned into a schema
        List<String> warnings = register("/META-INF/mconfig/bstest.mconfig-schema.json");
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("could not be read"), warnings.get(0));
        }

    private static List<String> register(String resource)
        {
        ConfigModuleDescriptor d = ConfigModuleDescriptor.builder("bstest-module")
                .capability("bstest", "BSTEST_").feature(NAME).bootstrapConfig(NAME, resource).build();
        ConfigFactorySettings settings = new ConfigFactorySettings();
        settings.setString(NAME, "bstest");
        ConfigFactoryInstanceContext ctx = new ConfigFactoryInstanceContext(settings);
        List<String> warnings = new ArrayList<>();
        ctx.setLogger(capturingLogger(warnings));
        ModuleBootstrapSchemas.of(Collections.singletonList(new ModuleLoader.LoadedModule("test.bstest", d, ModuleBootstrapSchemasTest.class))).register(ctx);
        assertSame(org.metabit.platform.support.config.schema.NullConfigSchema.INSTANCE, ctx.getSchemaRepository().getSchema("bstest"));
        return warnings;
        }

    private static ConfigLoggingInterface capturingLogger(List<String> warnings)
        {
        return (ConfigLoggingInterface) Proxy.newProxyInstance(ConfigLoggingInterface.class.getClassLoader(),
                new Class<?>[]{ConfigLoggingInterface.class}, (proxy, method, args)->
                    {
                    if (method.getName().equals("warn") && args != null && args.length == 1)
                        { warnings.add((String) args[0]); }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        }
}
//___EOF___
