import org.metabit.platform.support.config.impl.secrets.SecretsModule;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

module metabit.mconfig.secrets
    {
    requires transitive metabit.mconfig.core;

    // the package is internal and not exported (since 0.9.0): secret entries are core's (config.spi), and the adapter
    // is reached through the module descriptor only (MLIB-152)
    provides ConfigModuleInterface with SecretsModule;
    }
