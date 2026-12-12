import org.metabit.platform.support.config.impl.format.ini.IniFormatModule;

module metabit.mconfig.format.ini
    {
    requires transitive metabit.mconfig.core;

    // not exported (MLIB-93): internal, found through the module descriptor

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface
            with IniFormatModule;
    }
