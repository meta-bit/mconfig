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
     * the storage ID of the secret directories declared in {@link #DIRECTORIES}, for {@code STORAGE_TYPE_PRIORITIES};
     * category {@code SECRET_STORE_LOCAL}.
     *
     * @since 0.9.2
     */
    public static final String DECLARED_STORAGE_ID = "declared-secrets";

    /** the detail code of the event for a declared directory that is missing or unreadable at start. @since 0.9.2 */
    public static final String DIRECTORY_MISSING = "MOUNTED_SECRETS_DIRECTORY_MISSING";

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

    /**
     * secret directories the application declares, for platforms without a module of their own: Docker/Compose and
     * Podman secrets ({@code /run/secrets}), systemd credentials ({@code $CREDENTIALS_DIRECTORY}). Read by the
     * storage {@code declared-secrets}, which is active only when this list is not empty. Nothing is detected
     * automatically. Each entry is one of:
     * <ul>
     * <li>{@code [SCOPE:]DIR} - one subdirectory per configuration: {@code DIR/<config>/<key>};</li>
     * <li>{@code [SCOPE:]CONFIG=DIR} - flat, all files of {@code DIR} belong to configuration {@code CONFIG}:
     * {@code DIR/<key>};</li>
     * <li>{@code [SCOPE:]CONFIG=DIR/PREFIX*} - flat, only the files whose names start with {@code PREFIX}, which is
     * removed from the key: {@code admin=/run/secrets/admin_*} reads {@code admin_password} as key {@code password}
     * of configuration {@code admin}. A single trailing {@code *}, as in systemd's {@code ImportCredential=}.</li>
     * </ul>
     * The scope defaults to {@code SESSION}; {@code POLICY:} is refused outside test mode unless
     * {@link ConfigFeature#ALLOW_APPLICATION_POLICY_LOCATIONS} is set in code. Only absolute paths; relative paths,
     * {@code ..} segments and any other {@code *} are refused with a WARNING. A declared directory that is missing or
     * unreadable at start gives a WARNING and a {@code SOURCE_UNAVAILABLE} event
     * ({@code MOUNTED_SECRETS_DIRECTORY_MISSING}). Every value read is a secret.
     * <p>
     * Level {@code COMPONENT}: code, the component file, and runtime settings ({@code MCONFIG_RUNTIME_*} environment
     * variables, {@code -Dmconfig.runtime.*}) only if the application delegates them in code
     * ({@link ConfigFeature#ALLOW_MCONFIG_RUNTIME_SETTINGS}). No plain environment variable declares a directory:
     * an outside value would choose which file is read as a secret.
     *
     * @since 0.9.2
     */
    public static final ConfigFeatureInterface DIRECTORIES =
            new ConfigFeatureBase("MOUNTED_SECRETS_DIRECTORIES", ConfigFeature.ValueType.STRINGLIST);

    /** all settings of this module. */
    public static final List<ConfigFeatureInterface> ALL = List.of(MAX_VALUE_SIZE, DIRECTORIES);

    private MountedSecretsFeatures() { }
}
//___EOF___
