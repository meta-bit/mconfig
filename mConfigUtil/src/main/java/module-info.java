import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.util.loggers.UtilLoggersModule;

module metabit.mconfig.util
    {
    requires transitive metabit.mconfig.core;
    requires java.logging;

    exports org.metabit.platform.support.config.util;
    // util.impl is internal (MLIB-93): the views are reached through ConfigUtil

    provides ConfigModuleInterface with UtilLoggersModule;
    }