import org.metabit.platform.support.config.impl.source.filesystem.FilesystemModule;

module metabit.mconfig.source.filesystem
    {
    requires transitive metabit.mconfig.core;
    requires java.logging;

    // internal, used by mConfigSourceMountedSecrets (MountedDirectoryStorage extends FileConfigStorage; MLIB-169, MLIB-180).
    // Exported to everyone, not qualified: qualified exports fail in mixed setups (MLIB-93).
    exports org.metabit.platform.support.config.impl.source.filesystem;
    exports org.metabit.platform.support.config.source.filesystem;

    provides org.metabit.platform.support.config.interfaces.ConfigModuleInterface with FilesystemModule;
    }