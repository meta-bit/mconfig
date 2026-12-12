module metabit.mconfig.source.winregistry.jni
    {
    requires metabit.mconfig.core;
    exports org.metabit.platform.support.config.source.windowsregistry.jni;
    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with org.metabit.platform.support.config.source.windowsregistry.jni.WinRegistryJNIModule;
    }