package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.impl.logging.ConsoleLogging;
import org.metabit.platform.support.config.impl.logging.NullLogging;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.source.core.DefaultLayerStorage;
import org.metabit.platform.support.config.source.core.InMemoryLayerStorage;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * core's own module: the defaults and in-memory storages, the console and null loggers.
 * <p>
 * Its contributions are required: unlike other modules', a failure to create one fails {@code build()}. Its
 * registration missing means faulty packaging ({@link ServiceRegistrationCheck}). The factory itself is not a
 * contribution; core creates {@link DefaultConfigFactory} directly (MLIB-169, MLIB-177).
 * <p>
 * Internal implementation class.
 */
public final class CoreModule implements ConfigModuleInterface
{
    /** the module ID; reserved for core. */
    public static final String MODULE_ID = "core";

    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder(MODULE_ID)
                // literal IDs: StorageOrderTest reads them from the source; the providers report the same
                .storage("defaults", StorageCategory.IN_MEMORY,
                        ()->new SingleInstanceStorageProvider(DefaultLayerStorage.STORAGE_ID, "default values", DefaultLayerStorage::new))
                .storage("RAM-RUNTIME", StorageCategory.IN_MEMORY, ()->inMemory(ConfigScope.RUNTIME))
                .storage("RAM-SESSION", StorageCategory.IN_MEMORY, ()->inMemory(ConfigScope.SESSION))
                .logger("null", ()->new NullLogging())
                .logger("console", ()->new ConsoleLogging())
                .build();
        }

    private static SingleInstanceStorageProvider inMemory(ConfigScope scope)
        {
        String id = InMemoryLayerStorage.storageID(scope);
        return new SingleInstanceStorageProvider(id, "memory-"+scope.name().toLowerCase(java.util.Locale.ROOT), ()->new InMemoryLayerStorage(scope));
        }
}
//___EOF___
