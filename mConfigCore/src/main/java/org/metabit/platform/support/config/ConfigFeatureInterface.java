package org.metabit.platform.support.config;

/**
 * A feature: an <b>mConfig setting</b>, controlling the library itself rather than the application's
 * configuration. Core features are in {@link ConfigFeature}; modules define their own (e.g. {@code VaultFeatures})
 * while keeping type safety.
 * <p>
 * Not to be confused with "feature" in the sense of functionality, nor with facts (what mConfig finds out about
 * its environment): a feature says how mConfig should behave, a fact says where mConfig is. See the glossary
 * (documentation, 4.6).
 */
public interface ConfigFeatureInterface
{
    /**
     * Get the unique name of the feature.
     * @return the feature name (usually UPPER_SNAKE_CASE)
     */
    String name();

    /**
     * Get the type of the value this feature accepts.
     * @return the value type
     */
    ConfigFeature.ValueType getValueType();

    /**
     * Get the class type for SPECIAL_CLASS features.
     * @return the class type, or null if not a special class
     */
    Class<?> getClassType();

    /**
     * Get the default value for this feature.
     * @return the default value, or null if none
     */
    Object getDefaultValue();

    /**
     * Get the channels through which this feature may be set.
     * <p>
     * Code ({@code ConfigFactoryBuilder.setFeature()}) may always set a feature. Security-relevant features
     * are restricted, so that classpath resources and environment variables cannot change them
     * unless the application allowed it. See {@link ConfigFeature.SettingLevel}.
     *
     * @return the setting level; {@link ConfigFeature.SettingLevel#COMPONENT} unless overridden
     */
    default ConfigFeature.SettingLevel getSettingLevel()
        {
        return ConfigFeature.SettingLevel.COMPONENT;
        }

    /**
     * How a value from outside code (runtime settings, component file) counts against the value set in code, or
     * the default if code set none. See {@link ConfigFeature.SettingOverride}.
     *
     * @return the override rule; {@link ConfigFeature.SettingOverride#REPLACE} unless overridden
     * @since 0.9.0
     */
    default ConfigFeature.SettingOverride getSettingOverride()
        {
        return ConfigFeature.SettingOverride.REPLACE;
        }

}
//___EOF___
