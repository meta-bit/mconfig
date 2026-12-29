import org.metabit.platform.support.config.impl.CoreModule;
import org.metabit.platform.support.config.interfaces.*;


module metabit.mconfig.core
    {
    requires java.base;

    // since 0.9.0 the only service: every contribution (storage, format, logger, ...) comes through a module's
    // descriptor (MLIB-169)
    uses ConfigModuleInterface;

    // public API and SPI
    exports org.metabit.platform.support.config;
    exports org.metabit.platform.support.config.interfaces;
    exports org.metabit.platform.support.config.schema;
    exports org.metabit.platform.support.osdetection;
    exports org.metabit.platform.support.config.schema.repository;
    exports org.metabit.platform.support.config.schema.provider;
    exports org.metabit.platform.support.config.spi;
    exports org.metabit.platform.support.config.facts;

    // internal, not exported (MLIB-93 / MLIB-170 phase C): config.impl, config.impl.entry, config.impl.logging,
    // config.source.core, config.schema.impl, config.impl.util. mConfig's own modules use the public API only;
    // CoreInternalImportsTest (integrationtestsBase) keeps it so.

    provides ConfigModuleInterface with CoreModule;

    }
//___EOF___
