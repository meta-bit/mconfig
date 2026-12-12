package org.metabit.testing.platform.support.config.shaded;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigFactoryBuilder;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ShadedJarTest {

    @Test
    public void testConfigFactoryAvailable() {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "mConfigIT");
        assertNotNull(builder.build(), "ConfigFactory should be buildable");
    }

    /**
     * since 0.9.0 storages come in through the module service file (one per module, MLIB-169); the per-kind
     * service files are not read. The shaded JAR must keep the merged module file.
     */
    @Test
    public void testExpectedStoragesAvailable() {
        ServiceLoader<ConfigModuleInterface> loader = ServiceLoader.load(ConfigModuleInterface.class);

        Set<String> storageIDs = StreamSupport.stream(loader.spliterator(), false)
                .flatMap(m -> m.describe().getStorageIDs().stream())
                .collect(Collectors.toSet());

        assertTrue(storageIDs.contains("files"), "the filesystem storage should be contributed: "+storageIDs);
        assertTrue(storageIDs.contains("JAR"), "the JAR storage should be contributed: "+storageIDs);
    }
}
