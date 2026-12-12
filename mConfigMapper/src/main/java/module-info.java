module metabit.mconfig.mapper
{
    requires transitive metabit.mconfig.core;
    requires java.logging;

    exports org.metabit.platform.support.config.mapper;

    // saveTo() finds the installed formats without a factory, through the module descriptors
    uses org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

}
