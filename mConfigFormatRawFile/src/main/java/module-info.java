module metabit.mconfig.format.raw
    {
    requires transitive metabit.mconfig.core;

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with org.metabit.platform.support.config.impl.format.raw.RawFileFormatModule;
    }
