package org.metabit.platform.support.config.source.windowsregistry.jni;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

/**
 * Configuration features for the Windows Registry JNI configuration source.
 * Names start with {@code WINDOWS_REGISTRY_}, the prefix of the capability {@code windows-registry}.
 */
public final class WinRegistryJNIFeatures
{
    private WinRegistryJNIFeatures() {}

    /**
     * when using Windows Registry as config source, this is the root path to use.
     * if not set, it defaults to Software\&lt;companyName&gt;\&lt;applicationName&gt;\.
     * the root path is appended to the Hive (e.g. HKEY_CURRENT_USER).
     * Named {@code REGISTRY_BASE_PATH} before 0.9.0.
     */
    public static final ConfigFeatureInterface WINDOWS_REGISTRY_BASE_PATH = new ConfigFeatureBase("WINDOWS_REGISTRY_BASE_PATH", ConfigFeature.ValueType.STRING);

    /** all features of this module; declared through {@link WinRegistryJNIModule}. */
    static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(WINDOWS_REGISTRY_BASE_PATH);
}
//___EOF___
