package org.metabit.platform.support.config.source.kubernetes.fabric8;

import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.ConfigFeatureBase;

/**
 * Configuration features for the Kubernetes source module.
 */
public final class KubernetesFabric8Features
{
    /**
     * If true, the Kubernetes environment check in test() will be bypassed.
     * Useful for integration testing outside of a real Kubernetes cluster.
     */
    public static final ConfigFeatureInterface BYPASS_TEST =
        new ConfigFeatureBase("KUBERNETES_BYPASS_TEST", ConfigFeature.ValueType.BOOLEAN, false);

    /**
     * Largest value (in bytes) taken from a ConfigMap or Secret read through the API; a larger value is skipped with a
     * WARNING. Default and ceiling 1 MiB, the Kubernetes object limit. Lowering only: runtime settings and the component
     * file may lower it ({@code USE_MINIMUM}); a value above 1 MiB,
     * even from code, is ignored with a WARNING. Unlike the JDK-client module, the Fabric8 client reads the whole
     * response before mConfig sees it, so the check comes after reading. Before 0.9.0: {@code KUBERNETES_MAX_KEY_SIZE}.
     */
    public static final ConfigFeatureInterface MAX_VALUE_SIZE =
        new ConfigFeatureBase("KUBERNETES_MAX_VALUE_SIZE", ConfigFeature.ValueType.NUMBER, 1024L * 1024L)
                .withSettingOverride(ConfigFeature.SettingOverride.USE_MINIMUM);

    /** the fixed ceiling of {@link #MAX_VALUE_SIZE}: 1 MiB. */
    public static final long MAX_VALUE_SIZE_CEILING = 1024L * 1024L;

    /**
     * Accept any server certificate when no CA certificate file is present, e.g. for an https mock
     * API server with a self-signed certificate. Code only: it switches certificate checks off, so it is
     * never taken from files, the environment or the bootstrap configuration. Tests only.
     * Default: false
     */
    public static final ConfigFeatureInterface TRUST_ALL_CERTIFICATES =
        new ConfigFeatureBase("KUBERNETES_TRUST_ALL_CERTIFICATES", ConfigFeature.ValueType.BOOLEAN, null, false, ConfigFeature.SettingLevel.CODE_ONLY);

    /**
     * The name of the bootstrap configuration the connection settings are read from (API endpoint, namespace, mount
     * directories, ServiceAccount files, {@code allowInsecureTransport}); the module bundles its schema. Before 0.9.0
     * those were settings ({@code KUBERNETES_API_ENDPOINT}, …) and the name was fixed to {@code kubernetes}.
     */
    public static final ConfigFeatureInterface BOOTSTRAP_CONFIG_NAME =
        new ConfigFeatureBase("KUBERNETES_BOOTSTRAP_CONFIG_NAME", ConfigFeature.ValueType.STRING, "kubernetes");

    /** all features of this module, immutable; declared through the module descriptor ({@code KubernetesFabric8Module}). */
    public static final java.util.List<ConfigFeatureInterface> ALL = java.util.List.of(BYPASS_TEST, TRUST_ALL_CERTIFICATES,
            MAX_VALUE_SIZE, BOOTSTRAP_CONFIG_NAME);

    private KubernetesFabric8Features()
    {
    }
}
//___EOF___
