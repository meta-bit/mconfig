package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.source.filesystem.FilesystemFeatures;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: its settings ({@link FilesystemFeatures}), the file storage, schema discovery in the file
 * system, and the schema exporter.
 */
public final class FilesystemModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-filesystem")
                .capability(FilesystemFeatures.CAPABILITY_ID, FilesystemFeatures.PREFIX)
                .features(FilesystemFeatures.ALL)
                // a lower-only limit, as before 0.9.2 when it was a core setting
                .runtimeSetting(FilesystemFeatures.MAX_SIZE.name(), FilesystemFeatures.MAX_SIZE)
                // the installation's folder, where the launcher is not recognised (since 0.9.2)
                .runtimeSetting(FilesystemFeatures.APPLICATION_DIRECTORY.name(), FilesystemFeatures.APPLICATION_DIRECTORY)
                // the names these settings had as core settings, before 0.9.2; removed in 0.9.10
                .deprecatedAlias("ADDITIONAL_RUNTIME_DIRECTORIES", FilesystemFeatures.ADDITIONAL_RUNTIME_DIRECTORIES)
                .deprecatedAlias("ADDITIONAL_USER_DIRECTORIES", FilesystemFeatures.ADDITIONAL_USER_DIRECTORIES)
                .deprecatedAlias("NO_DEFAULT_DIRECTORIES", FilesystemFeatures.NO_DEFAULT_DIRECTORIES)
                .deprecatedAlias("FILE_MAX_SIZE", FilesystemFeatures.MAX_SIZE)
                .deprecatedAlias("FILE_HOST_CREATE_LOCATION", FilesystemFeatures.HOST_CREATE_LOCATION)
                .storage("files", StorageCategory.LOCAL,
                        ()->new SingleInstanceStorageProvider(FileConfigStorage.STORAGE_ID, "files", FileConfigStorage::new))
                .schemaProvider("files", ()->new FilesystemConfigSchemaProvider())
                .factoryHook("filesystem-schema-exporter", ()->new ConfigSchemaExporterComponent())
                .build();
        }
}
//___EOF___
