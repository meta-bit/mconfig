import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;
import org.metabit.platform.support.config.source.hardcoded.JarModule;

module metabit.mconfig.source.jar
    {
    exports org.metabit.platform.support.config.source.hardcoded;
    provides ConfigModuleInterface with JarModule;
    requires metabit.mconfig.core;
    }