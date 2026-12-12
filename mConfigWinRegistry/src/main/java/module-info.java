module metabit.mconfig.source.winregistry
    {
    requires metabit.mconfig.core;
    requires org.jnrproject.ffi;
    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with org.metabit.platform.support.config.source.windowsregistry.WinRegistryModule;
    }