package org.metabit.platform.support.config.source.mounted;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureBase;
import org.metabit.platform.support.config.ConfigFeatureInterface;

import java.util.List;

/**
 * settings (features) of the mounted-secrets module.
 *
 * @since 0.9.0
 */
public final class MountedSecretsFeatures
{
    /** the fixed ceiling of {@link #MAX_VALUE_SIZE}: 1 MiB, the size limit of a Kubernetes Secret. */
    public static final long MAX_VALUE_SIZE_CEILING = 1024L*1024L;

    /**
     * the largest value read from a mounted secret directory, in bytes (one file is one value). Default and ceiling
     * 1 MiB. Lowering only: runtime settings and the component file may lower it
     * ({@link ConfigFeature.SettingOverride#USE_MINIMUM}); a value above 1 MiB, even from code, is ignored with a
     * WARNING. Reference limits: AWS Secrets Manager and GCP Secret Manager 64 KiB, Azure Key Vault 25 KiB,
     * HashiCorp Vault 512 KiB to 1 MiB, Kubernetes Secret 1 MiB.
     */
    public static final ConfigFeatureInterface MAX_VALUE_SIZE =
            new ConfigFeatureBase("MOUNTED_SECRETS_MAX_VALUE_SIZE", ConfigFeature.ValueType.NUMBER, (int) MAX_VALUE_SIZE_CEILING)
                    .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);

    /** all settings of this module. */
    public static final List<ConfigFeatureInterface> ALL = List.of(MAX_VALUE_SIZE);

    private MountedSecretsFeatures() { }
}
//___EOF___
