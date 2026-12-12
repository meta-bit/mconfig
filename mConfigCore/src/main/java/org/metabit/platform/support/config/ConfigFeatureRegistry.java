package org.metabit.platform.support.config;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry for all configuration features (core and extension).
 * Supports case-insensitive lookup and provides type information for validation.
 * <p>
 * Module features are registered from the modules' descriptors at the start of {@code build()}
 * ({@link org.metabit.platform.support.config.interfaces.ConfigModuleInterface}). Deprecated feature names
 * (aliases) resolve to the feature that replaces them.
 *
 * @deprecated since 0.9.0, to be removed in 0.9.10 (MLIB-169). The registry is static: it holds the features of
 * every module any factory in the process has seen, refused ones and other class loaders' included. Each factory
 * now has a catalogue of its own, holding core's features and those of the modules it accepted; mConfig looks
 * names up there. Until removal, the registry still serves lookups by name before a factory exists
 * ({@code ConfigFactoryBuilder.setFeature(String, Object)}). Set module features with their constants
 * ({@code setFeature(VaultFeatures.ADDRESS, ...)}) rather than by name.
 */
@Deprecated
public final class ConfigFeatureRegistry
{
    private static final Map<String, ConfigFeatureInterface> registry = new ConcurrentHashMap<>();
    private static final Map<String, ConfigFeatureInterface> aliases  = new ConcurrentHashMap<>();

    private ConfigFeatureRegistry() {}

    /**
     * Register a configuration feature.
     * @param feature the feature to register
     */
    public static void register(ConfigFeatureInterface feature)
    {
        String normalizedName = normalize(feature.name());
        registry.put(normalizedName, feature);
    }

    /**
     * Register a deprecated name for a feature. Lookups by the old name return the feature; callers that set a
     * feature by name use {@link #isDeprecatedAlias(String)} to warn.
     *
     * @param oldName the deprecated name
     * @param feature the feature replacing it
     * @since 0.9.0
     */
    public static void registerDeprecatedAlias(String oldName, ConfigFeatureInterface feature)
    {
        aliases.put(normalize(oldName), feature);
    }

    /**
     * Whether a name is a deprecated alias rather than a feature's own name.
     *
     * @param name the name, case-insensitive
     * @return true for a registered alias that is not also a feature name
     * @since 0.9.0
     */
    public static boolean isDeprecatedAlias(String name)
    {
        if (name == null) return false;
        String n = normalize(name);
        return !registry.containsKey(n) && aliases.containsKey(n);
    }

    /**
     * Get a registered configuration feature by name.
     * @param name the name of the feature (case-insensitive); a deprecated alias returns the feature replacing it
     * @return the feature, or null if not found
     */
    public static ConfigFeatureInterface get(String name)
    {
        if (name == null) return null;
        String n = normalize(name);
        ConfigFeatureInterface feature = registry.get(n);
        return (feature != null) ? feature : aliases.get(n);
    }

    /**
     * Get all registered configuration features.
     * @return a map of all registered features (normalized name to feature); aliases are not included
     */
    public static Map<String, ConfigFeatureInterface> getAll()
    {
        return new ConcurrentHashMap<>(registry);
    }

    private static String normalize(String name)
    {
        return name.toUpperCase(Locale.ROOT).replace("_", "");
    }
}
//___EOF___
