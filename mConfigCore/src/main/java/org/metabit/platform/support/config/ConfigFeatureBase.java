package org.metabit.platform.support.config;

import java.util.Objects;

/**
 * Basic implementation of ConfigFeatureInterface.
 * Implements equals and hashCode based on the feature name to allow
 * different modules to define the same feature and have it resolve to the same value.
 */
public class ConfigFeatureBase implements ConfigFeatureInterface
{
    private final String name;
    private final ConfigFeature.ValueType valueType;
    private final Class<?> classType;
    private final Object defaultValue;
    private final ConfigFeature.SettingLevel settingLevel;
    private final ConfigFeature.SettingOverride settingOverride;

    public ConfigFeatureBase(String name, ConfigFeature.ValueType valueType)
    {
        this(name, valueType, null, null);
    }

    public ConfigFeatureBase(String name, ConfigFeature.ValueType valueType, Object defaultValue)
    {
        this(name, valueType, null, defaultValue);
    }

    public ConfigFeatureBase(String name, ConfigFeature.ValueType valueType, Class<?> classType, Object defaultValue)
    {
        this(name, valueType, classType, defaultValue, ConfigFeature.SettingLevel.COMPONENT);
    }

    /**
     * a feature with a restricted setting level, e.g. {@link ConfigFeature.SettingLevel#CODE_ONLY} for
     * settings that lower security and must not come from files or the environment.
     * There is deliberately no four-argument variant without {@code classType}: it would make existing calls
     * such as {@code (name, type, SomeClass.class, null)} ambiguous.
     *
     * @param name         feature name
     * @param valueType    value type
     * @param classType    expected class of the value, or null
     * @param defaultValue default value
     * @param settingLevel who may set the feature; not null
     */
    public ConfigFeatureBase(String name, ConfigFeature.ValueType valueType, Class<?> classType, Object defaultValue, ConfigFeature.SettingLevel settingLevel)
    {
        this(name, valueType, classType, defaultValue, settingLevel, ConfigFeature.SettingOverride.REPLACE);
    }

    private ConfigFeatureBase(String name, ConfigFeature.ValueType valueType, Class<?> classType, Object defaultValue, ConfigFeature.SettingLevel settingLevel, ConfigFeature.SettingOverride settingOverride)
    {
        this.name = name;
        this.valueType = valueType;
        this.classType = classType;
        this.defaultValue = defaultValue;
        this.settingLevel = Objects.requireNonNull(settingLevel, "settingLevel");
        this.settingOverride = Objects.requireNonNull(settingOverride, "settingOverride");
        if (!settingOverride.appliesTo(valueType))
            { throw new IllegalArgumentException(settingOverride+" needs a NUMBER or BOOLEAN feature: "+name); }
    }

    /**
     * a copy of this feature with another override rule, e.g. {@link ConfigFeature.SettingOverride#USE_MINIMUM}
     * for a size limit that values from outside code may only lower.
     *
     * @param settingOverride how a value from outside code counts against the value set in code; not null
     * @return the copy
     * @throws IllegalArgumentException if the rule does not fit the feature's value type
     * @since 0.9.0
     */
    public ConfigFeatureBase withSettingOverride(ConfigFeature.SettingOverride settingOverride)
    {
        return new ConfigFeatureBase(name, valueType, classType, defaultValue, settingLevel, settingOverride);
    }

    @Override
    public ConfigFeature.SettingLevel getSettingLevel()
    {
        return settingLevel;
    }

    @Override
    public ConfigFeature.SettingOverride getSettingOverride()
    {
        return settingOverride;
    }

    @Override
    public String name()
    {
        return name;
    }

    @Override
    public ConfigFeature.ValueType getValueType()
    {
        return valueType;
    }

    @Override
    public Class<?> getClassType()
    {
        return classType;
    }

    @Override
    public Object getDefaultValue()
    {
        return defaultValue;
    }

    @Override
    public boolean equals(Object o)
    {
        if (this == o) return true;
        if (!(o instanceof ConfigFeatureInterface)) return false;
        ConfigFeatureInterface that = (ConfigFeatureInterface) o;
        return Objects.equals(name, that.name());
    }

    @Override
    public int hashCode()
    {
        return Objects.hash(name);
    }

    @Override
    public String toString()
    {
        return name;
    }
}
//___EOF___
