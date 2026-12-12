import org.metabit.platform.support.config.impl.format.javaproperties.JavaPropertiesFormatModule;

module metabit.mconfig.format.javaproperties
    {
    requires transitive metabit.mconfig.core;

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with JavaPropertiesFormatModule;
    }
