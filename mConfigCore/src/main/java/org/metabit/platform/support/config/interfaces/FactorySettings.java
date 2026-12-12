package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.impl.ConfigFactorySettings;

import java.util.List;
import java.util.Map;

/**
 * the mConfig settings (features) of one factory, read-only: what storages, formats, loggers and other module
 * contributions read to decide how to behave.
 * <p>
 * A getter throws {@link IllegalArgumentException} if the feature has a different value type. A feature that was not
 * set returns its default value.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0, replacing the internal {@code impl.ConfigFactorySettings} in SPI signatures (MLIB-93 phase B)
 */
public interface FactorySettings
{
    /**
     * @param feature a feature of value type BOOLEAN
     * @return its value; false if neither set nor given a default
     */
    Boolean getBoolean(ConfigFeatureInterface feature);

    /**
     * @param feature a feature of value type STRING
     * @return its value; null if neither set nor given a default
     */
    String getString(ConfigFeatureInterface feature);

    /**
     * @param feature a feature of value type NUMBER
     * @return its value as an int; 0 if neither set nor given a default
     */
    Integer getInteger(ConfigFeatureInterface feature);

    /**
     * @param feature a feature of value type STRINGLIST
     * @return its value, unmodifiable; empty if not set
     */
    List<String> getStrings(ConfigFeatureInterface feature);

    /**
     * @param feature       a feature of value type SPECIAL_CLASS
     * @param expectedClass the class the caller expects
     * @param <T>           the class the caller expects
     * @return its value; null if not set
     * @throws IllegalArgumentException if the value is of another class
     */
    <T> T getObject(ConfigFeatureInterface feature, Class<T> expectedClass);

    /**
     * @param feature a feature
     * @return true if it has a value, set or default; always true for BOOLEAN features
     */
    boolean isSet(ConfigFeatureInterface feature);

    /**
     * whether a feature was set explicitly (in code, through runtime settings or in the component file), as opposed
     * to holding its default value. A module uses this to let an explicit setting win over its bootstrap configuration.
     *
     * @param feature a feature
     * @return true if set explicitly; false if it holds its default or no value
     * @since 0.9.0
     */
    boolean isExplicitlySet(ConfigFeatureInterface feature);

    /**
     * look a feature up by name, among the features this factory knows (core's and those of its accepted modules).
     * For a module that reads another module's feature without depending on it.
     *
     * @param name a feature name or deprecated alias, case-insensitive
     * @return the feature, or null if this factory does not know it
     */
    ConfigFeatureInterface lookupFeature(String name);

    /**
     * settings outside a factory, for code that uses a format on its own (e.g. an export to a file).
     *
     * @param values feature values; features not listed keep their defaults
     * @return immutable settings
     * @throws IllegalArgumentException if a value does not fit its feature's value type
     */
    static FactorySettings of(Map<? extends ConfigFeatureInterface, ?> values)
        {
        return ConfigFactorySettings.immutableOf(values);
        }
}
//___EOF___
