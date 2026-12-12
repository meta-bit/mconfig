import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.logging.Slf4jLoggingModule;

module metabit.mconfig.logging.slf4j
    {
    exports org.metabit.platform.support.config.logging;
    provides ConfigModuleInterface with Slf4jLoggingModule;

    requires metabit.mconfig.core;
    requires org.slf4j;
    }