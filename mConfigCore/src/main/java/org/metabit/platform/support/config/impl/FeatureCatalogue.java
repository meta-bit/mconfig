package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.*;

/**
 * the features one factory knows: core's, plus those of the modules it accepted, with their deprecated aliases
 * (MLIB-169, phase 1). Unlike the static {@code ConfigFeatureRegistry}, a module refused here, or present only for
 * another factory (another class loader), is unknown here.
 * <p>
 * Names compare as in {@code ConfigFeatureRegistry}: case and underscores do not count.
 * <p>
 * Internal implementation class.
 */
public final class FeatureCatalogue
{
    private final Map<String, ConfigFeatureInterface> features = new LinkedHashMap<>();
    private final Map<String, ConfigFeatureInterface> aliases  = new LinkedHashMap<>();

    FeatureCatalogue()
        {
        for (ConfigFeature f : ConfigFeature.values())
            { features.put(normalize(f.name()), f); }
        }

    void add(ConfigFeatureInterface feature)
        {
        features.put(normalize(feature.name()), feature);
        }

    void addAlias(String oldName, ConfigFeatureInterface feature)
        {
        aliases.put(normalize(oldName), feature);
        }

    /**
     * @param name a feature name or deprecated alias, case-insensitive
     * @return the feature, or null if this factory knows none of that name
     */
    public ConfigFeatureInterface get(String name)
        {
        if (name == null)
            { return null; }
        String n = normalize(name);
        ConfigFeatureInterface f = features.get(n);
        return (f != null) ? f : aliases.get(n);
        }

    /**
     * @param name a name, case-insensitive
     * @return true for a deprecated alias that is not also a feature name
     */
    public boolean isDeprecatedAlias(String name)
        {
        if (name == null)
            { return false; }
        String n = normalize(name);
        return !features.containsKey(n) && aliases.containsKey(n);
        }

    /** @return all features, core's first; unmodifiable */
    public Collection<ConfigFeatureInterface> getAll()
        {
        return Collections.unmodifiableCollection(features.values());
        }

    private static String normalize(String name)
        {
        return name.toUpperCase(Locale.ROOT).replace("_", "");
        }
}
//___EOF___
