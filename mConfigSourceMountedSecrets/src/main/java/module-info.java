import org.metabit.platform.support.config.impl.source.mounted.MountedSecretsModule;

module metabit.mconfig.source.mounted.secrets
    {
    requires transitive metabit.mconfig.core;
    requires transitive metabit.mconfig.source.filesystem;

    // the storages for mounted directories; platform modules (Kubernetes) contribute them under their own IDs (MLIB-180)
    exports org.metabit.platform.support.config.source.mounted;

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with MountedSecretsModule;
    }
