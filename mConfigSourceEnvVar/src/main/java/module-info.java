module metabit.mconfig.source.envvar
    {
    requires metabit.mconfig.core;
    exports org.metabit.platform.support.config.source.envvar;
    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with org.metabit.platform.support.config.source.envvar.EnvVarModule;
    }