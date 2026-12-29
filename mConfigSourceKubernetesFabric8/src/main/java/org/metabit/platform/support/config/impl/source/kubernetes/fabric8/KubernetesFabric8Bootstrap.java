package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.Configuration;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;
import org.metabit.platform.support.config.spi.LogSafe;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * The module's bootstrap configuration ({@code kubernetes} by default, {@link KubernetesFabric8Features#BOOTSTRAP_CONFIG_NAME}):
 * its keys, and the restricted read. Defaults and types come from the schema the module bundles
 * ({@code /META-INF/mconfig/source-kubernetes-fabric8.mconfig-schema.json}, MLIB-183).
 */
final class KubernetesFabric8Bootstrap
{
    private KubernetesFabric8Bootstrap() {}

    /**
     * the ServiceAccount token every pod gets. Decides whether the module runs at all (outside a pod: BYPASS_TEST);
     * read before any configuration exists, so it is fixed. A custom {@link #TOKEN_PATH} applies to the login.
     */
    static final String STANDARD_SA_TOKEN_PATH = "/var/run/secrets/kubernetes.io/serviceaccount/token";

    static final String API_ENDPOINT     = "apiEndpoint";
    static final String NAMESPACE        = "namespace";
    static final String CONFIG_DIRS      = "configDirs";
    static final String SECRETS_DIRS     = "secretsDirs";
    static final String TOKEN_PATH       = "serviceAccount/tokenPath";
    static final String NAMESPACE_PATH   = "serviceAccount/namespacePath";
    static final String CA_CERT_PATH     = "serviceAccount/caCertPath";
    static final String ALLOW_INSECURE   = "allowInsecureTransport";
    static final String READ_OWN_POD     = "readOwnPod"; // since 0.9.2: role, node, host stability from the own pod
    static final String POD_NAME         = "podName";    // since 0.9.2: the own pod's name; default: the host name

    /**
     * Unlike Vault, AWS and ZooKeeper, which read only the four local scopes, Kubernetes also reads SESSION and
     * RUNTIME, deliberately: in a pod, the environment is set by the pod spec and the kubelet (deployment
     * configuration, not foreign input), and RUNTIME carries intentional overrides from code. Neither scope is served
     * by a source that depends on this module, so there is no circular read.
     */
    static final EnumSet<ConfigScope> SCOPES = EnumSet.of(ConfigScope.PRODUCT, ConfigScope.HOST, ConfigScope.USER,
            ConfigScope.APPLICATION, ConfigScope.SESSION, ConfigScope.RUNTIME);

    /** @return the bootstrap configuration under its current name */
    static Configuration read(BootstrapConfigContext bootstrapCtx, FactorySettings settings)
        {
        return bootstrapCtx.getRestrictedConfig(settings.getString(KubernetesFabric8Features.BOOTSTRAP_CONFIG_NAME), SCOPES);
        }

    /** @return the value, or null if missing; an invalid value is logged and taken as missing */
    static String string(Configuration config, String key, ConfigLoggingInterface logger)
        {
        try
            {
            String value = config.getString(key);
            return (value == null) ? null : value.trim();
            }
        catch (ConfigException e)
            {
            warnInvalid(e, key, logger);
            return null;
            }
        }

    /** @return the value, or null if missing; an invalid value is logged and taken as missing */
    static Boolean bool(Configuration config, String key, ConfigLoggingInterface logger)
        {
        try
            { return config.getBoolean(key); }
        catch (ConfigException e)
            {
            warnInvalid(e, key, logger);
            return null;
            }
        }

    /** @return the directories of a comma-separated list; entries that can't be paths are skipped */
    static List<Path> directories(String commaSeparated)
        {
        List<Path> result = new ArrayList<>();
        if (commaSeparated == null)
            { return result; }
        for (String entry : commaSeparated.split(","))
            {
            String trimmed = entry.trim();
            if (trimmed.isEmpty())
                { continue; }
            try
                { result.add(Paths.get(trimmed)); }
            catch (InvalidPathException e)
                { } // not a directory that can exist; skipped like a missing one
            }
        return result;
        }

    private static void warnInvalid(ConfigException e, String key, ConfigLoggingInterface logger)
        {
        if ((e.getReason() != ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY) && (logger != null))
            { logger.warn("KubernetesFabric8ConfigStorage: ignoring invalid bootstrap setting "+key+": "+LogSafe.text(e.getMessage())); }
        }
}
//___EOF___
