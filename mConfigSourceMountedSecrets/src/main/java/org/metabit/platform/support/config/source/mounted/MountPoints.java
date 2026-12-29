package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * the mount points of one deployment platform, as its module configures them; for {@link MountedDirectoryStorage}
 * and {@link SecretDirectoryStorage}. Stability: evolving.
 * <p>
 * {@link SecretDirectoryStorage} asks for {@link MountPoint}s ({@link #mountPointsFromSettings},
 * {@link #mountPointsAfterBootstrap}); by default these are the plain directories as platform defaults. An
 * implementation that knows more (scope, bound configuration, prefix, declared) overrides them (since 0.9.2).
 *
 * @since 0.9.0
 */
public interface MountPoints
{
    /**
     * @param settings the factory's settings
     * @return the mount points known from the settings (or the platform's defaults)
     */
    List<Path> fromSettings(FactorySettings settings);

    /**
     * mount points the module's bootstrap configuration adds or changes; read in postInit().
     *
     * @param bootstrapCtx the restricted view for bootstrap configuration
     * @param settings     the factory's settings
     * @return further mount points; empty if none
     */
    default List<Path> afterBootstrap(BootstrapConfigContext bootstrapCtx, FactorySettings settings) { return Collections.emptyList(); }

    /**
     * the mount points known from the settings, with how they are read. Default: {@link #fromSettings} as platform
     * defaults.
     *
     * @param settings the factory's settings
     * @param logger   for warnings about entries that are refused; may be null
     * @return the mount points
     * @since 0.9.2
     */
    default List<MountPoint> mountPointsFromSettings(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return asPlatformDefaults(fromSettings(settings));
        }

    /**
     * the mount points the bootstrap configuration adds, with how they are read. Default: {@link #afterBootstrap} as
     * platform defaults.
     *
     * @param bootstrapCtx the restricted view for bootstrap configuration
     * @param settings     the factory's settings
     * @return further mount points; empty if none
     * @since 0.9.2
     */
    default List<MountPoint> mountPointsAfterBootstrap(BootstrapConfigContext bootstrapCtx, FactorySettings settings)
        {
        return asPlatformDefaults(afterBootstrap(bootstrapCtx, settings));
        }

    /**
     * @param paths directories; null entries are dropped
     * @return the directories as platform-default mount points
     * @since 0.9.2
     */
    static List<MountPoint> asPlatformDefaults(List<Path> paths)
        {
        if ((paths == null) || paths.isEmpty())
            { return Collections.emptyList(); }
        List<MountPoint> result = new ArrayList<>(paths.size());
        for (Path path : paths)
            {
            if (path != null)
                { result.add(MountPoint.platformDefault(path)); }
            }
        return Collections.unmodifiableList(result);
        }
}
//___EOF___
