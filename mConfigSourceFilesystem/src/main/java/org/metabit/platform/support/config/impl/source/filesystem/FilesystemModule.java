package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/** describes this module: the file storage, schema discovery in the file system, and the schema exporter. */
public final class FilesystemModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-filesystem")
                .storage("files", StorageCategory.LOCAL,
                        ()->new SingleInstanceStorageProvider(FileConfigStorage.STORAGE_ID, "files", FileConfigStorage::new))
                .schemaProvider("files", ()->new FilesystemConfigSchemaProvider())
                .factoryHook("filesystem-schema-exporter", ()->new ConfigSchemaExporterComponent())
                .build();
        }
}
//___EOF___
