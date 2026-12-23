package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * schema discovery on the class path, as an application sees it: the modules on the class path contribute their schema
 * providers through their module descriptors (since 0.9.0; before, through {@code META-INF/services}), and a schema
 * next to the configuration's defaults applies. Runs with failsafe, after packaging.
 */
public class SchemaDiscoveryIT
{
    @Test
    void classpathAndFilesystemSchemaProvidersAreContributed() throws ConfigCheckedException
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "mConfigIT").setTestMode(true).build())
            {
            List<String> accepted = ConfigFactoryDiagnostics.of(factory).getDecisions().stream()
                    .filter(d -> d.getKind() == ContributionKind.SCHEMA_PROVIDER && d.isAccepted())
                    .map(ModuleReport.Decision::getContributionID)
                    .collect(Collectors.toList());
            assertTrue(accepted.contains("classpath"), "schema providers: " + accepted);
            assertTrue(accepted.contains("files"), "schema providers: " + accepted);
            }
        }

    /** {@code .config/metabit/mConfigIT/testconfig.mconfig-schema.json} on the test class path; no configuration file. */
    @Test
    void schemaOnTheClassPathApplies() throws ConfigCheckedException
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "mConfigIT").setTestMode(true).build())
            {
            Configuration config = factory.getConfig("testconfig");
            assertEquals(8080, config.getInteger("server/port"), "the schema DEFAULT");
            }
        }
}
//___EOF___
