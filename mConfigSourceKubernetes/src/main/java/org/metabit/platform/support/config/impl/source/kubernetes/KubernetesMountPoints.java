package org.metabit.platform.support.config.impl.source.kubernetes;

import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.mounted.MountPoints;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * where the ConfigMap or the Secret volumes are mounted: {@code configDirs} or {@code secretsDirs} (comma-separated)
 * in the module's bootstrap configuration; defaults {@code /etc/config} and {@code /etc/secrets} from its schema. Known
 * only after the bootstrap read, so all mount points arrive through {@link #afterBootstrap} (MLIB-183).
 */
final class KubernetesMountPoints implements MountPoints
{
    /** which volumes. */
    enum Kind { CONFIG_MAPS, SECRETS }

    private final Kind kind;

    KubernetesMountPoints(Kind kind)
        {
        this.kind = kind;
        }

    /** {@inheritDoc} None: the directories come from the bootstrap configuration. */
    @Override
    public List<Path> fromSettings(FactorySettings settings)
        {
        return Collections.emptyList();
        }

    /** {@inheritDoc} The same restricted read the API storage makes. */
    @Override
    public List<Path> afterBootstrap(BootstrapConfigContext bootstrapCtx, FactorySettings settings)
        {
        Configuration config;
        try
            {
            config = KubernetesBootstrap.read(bootstrapCtx, settings);
            }
        catch (RuntimeException e)
            {
            return Collections.emptyList();
            }
        String key = (kind == Kind.CONFIG_MAPS) ? KubernetesBootstrap.CONFIG_DIRS : KubernetesBootstrap.SECRETS_DIRS;
        return KubernetesBootstrap.directories(KubernetesBootstrap.string(config, key, bootstrapCtx.getLogger()));
        }
}
//___EOF___
