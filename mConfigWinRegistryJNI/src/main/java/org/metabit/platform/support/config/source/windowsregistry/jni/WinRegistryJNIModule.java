package org.metabit.platform.support.config.source.windowsregistry.jni;

import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.SingleInstanceStorageProvider;

/**
 * describes this module: the Windows registry storage (JNI) and its features ({@link WinRegistryJNIFeatures}).
 * It shares the capability {@code windows-registry} with the jnr-ffi module; only one of the two may be used.
 * The feature name before 0.9.0, {@code REGISTRY_BASE_PATH}, is removed.
 */
public final class WinRegistryJNIModule implements ConfigModuleInterface
{
    @Override
    public ConfigModuleDescriptor describe()
        {
        return ConfigModuleDescriptor.builder("source-winregistry-jni")
                .capability("windows-registry", "WINDOWS_REGISTRY_")
                .features(WinRegistryJNIFeatures.ALL)
                .storage("registryjni", StorageCategory.LOCAL, ()->new SingleInstanceStorageProvider(WindowsRegistryJNISource.STORAGE_ID,
                        "Windows registry (JNI)", WindowsRegistryJNISource::runsHere, WindowsRegistryJNISource::new))
                .build();
        }
}
//___EOF___
