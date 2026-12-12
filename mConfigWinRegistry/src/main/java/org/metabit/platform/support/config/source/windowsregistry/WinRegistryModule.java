package org.metabit.platform.support.config.source.windowsregistry;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: the Windows registry storage (jnr-ffi) and its features ({@link WinRegistryFeatures}).
 * It shares the capability {@code windows-registry} with the JNI module; only one of the two may be used.
 * The feature name before 0.9.0, {@code REGISTRY_BASE_PATH}, is removed.
 */
public final class WinRegistryModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-winregistry")
                .capability("windows-registry", "WINDOWS_REGISTRY_")
                .features(WinRegistryFeatures.ALL)
                .storage("registry", StorageCategory.LOCAL, ()->new SingleInstanceStorageProvider(WindowsRegistryConfigSource.STORAGE_ID,
                        "Windows registry", WindowsRegistryConfigSource::runsHere, WindowsRegistryConfigSource::new))
                .build();
        }
}
//___EOF___
