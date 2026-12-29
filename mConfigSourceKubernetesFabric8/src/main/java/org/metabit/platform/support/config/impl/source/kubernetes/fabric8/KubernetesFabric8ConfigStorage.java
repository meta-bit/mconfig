package org.metabit.platform.support.config.impl.source.kubernetes.fabric8;

import io.fabric8.kubernetes.api.model.ConfigMap;
import org.metabit.platform.support.config.source.kubernetes.fabric8.KubernetesFabric8Features;
import io.fabric8.kubernetes.api.model.Secret;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.ConfigBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.Watch;
import io.fabric8.kubernetes.client.Watcher;
import io.fabric8.kubernetes.client.WatcherException;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.spi.TransportSecurity;
import org.metabit.platform.support.config.interfaces.BootstrapConfigContext;
import org.metabit.platform.support.config.interfaces.ConfigFactsPublisher;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.BlobSink;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.InMemoryLayer;
import org.metabit.platform.support.config.spi.ParseProblemReporter;
import org.metabit.platform.support.config.interfaces.ConfigFileFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import java.io.ByteArrayInputStream;
import java.io.InputStream;

import java.io.File;
import java.net.URI;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Function;

/**
 * Kubernetes-based configuration storage module for mConfig.
 * Supports both API-based (ConfigMaps/Secrets) and filesystem-based (/etc/config, /etc/secrets) lookups.
 */
public class KubernetesFabric8ConfigStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "kubernetes-fabric8";
    /** the storage of the mounted ConfigMap and Secret volumes, contributed by this module (MLIB-169). */
    static final String MOUNTS_STORAGE_ID = "kubernetes-mounts";
    /** the storage of the mounted Secret volumes, contributed by this module (MLIB-180). */
    static final String SECRET_MOUNTS_STORAGE_ID = "kubernetes-secret-mounts";


    private          ConfigFactoryContext         context;
    private          ConfigLoggingInterface       logger;
    private volatile KubernetesClient             client; // null once closed; read by the client's watch threads
    private final    Map<String, Watch>           watches = new java.util.concurrent.ConcurrentHashMap<>();
    // per resource ("ns/kind/name"), since 0.9.1; one flag for all before, taken by whichever location asked first
    private final    Set<String>                  changedResources = java.util.concurrent.ConcurrentHashMap.newKeySet(); // a watch reported a change
    private final    Map<String, Long>            readAgainAt      = new java.util.concurrent.ConcurrentHashMap<>(); // watch lost or read failed
    private final    Map<String, Long>            retryDelay       = new java.util.concurrent.ConcurrentHashMap<>(); // current backoff, ms
    private final    Map<String, Object>          lastRead         = new HashMap<>(); // ConfigMap or a copy of a Secret's data (guarded by itself)
    private volatile boolean                      closing          = false;
    private static final long                     RETRY_DELAY_MIN_MS = 1000;
    private static final long                     RETRY_DELAY_MAX_MS = 60_000;

    // from the bootstrap configuration (postInit); defaults from the module's schema (MLIB-183)
    private String saTokenPath;
    private String saNamespacePath;
    private String saCaCertPath;
    private String apiEndpoint;
    private String namespace      = null;
    private String knownNamespace = null;  // configured or from the ServiceAccount, not the fallback (MLIB-158)
    private boolean readOwnPod    = false; // bootstrap "readOwnPod" (MLIB-158)
    private String podName        = null;  // bootstrap "podName"; null: the host name
    private boolean allowInsecureTransport = false;
    private boolean trustAllCertificates   = false; // code only; never from the bootstrap configuration
    private long   maxKeySize     = 1024L*1024L;

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    /**
     * in a pod (the standard ServiceAccount token is present), or with BYPASS_TEST; never in test mode without it. Also the test() of
     * the mounts storage: mounted volumes are read where the API storage would run, as before 0.9.0.
     *
     * @param settings the factory's settings
     * @param logger   the factory's logger
     * @return true if Kubernetes storages may run here
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        if (Boolean.TRUE.equals(settings.getBoolean(KubernetesFabric8Features.BYPASS_TEST)))
            {
            return true;
            }
        // in test mode, no connection to a real cluster unless bypassed (as in mConfigSourceKubernetes)
        if (Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)))
            {
            return false;
            }

        // in a pod: the standard ServiceAccount token. Fixed, since no configuration can be read yet (MLIB-183)
        return new File(KubernetesFabric8Bootstrap.STANDARD_SA_TOKEN_PATH).exists();
        }

    @Override
    public boolean init(ConfigFactoryContext context)
        {
        this.context = context;
        this.logger = context.getLogger();

        resolveSettingsFromFactorySettings(context.getSettings());

        // the mounted volumes are read by the kubernetes-fabric8-mounts storage, which finds them itself
        // (KubernetesFabric8MountPoints)
        return true;
        }

    /** the module-wide settings; everything else comes from the bootstrap configuration. */
    private void resolveSettingsFromFactorySettings(FactorySettings settings)
        {
        // NUMBER features are read through getInteger() (getObject() is for SPECIAL_CLASS features); a size in bytes fits an int
        Integer maxValueSizeObj = settings.getInteger(KubernetesFabric8Features.MAX_VALUE_SIZE);
        if (maxValueSizeObj != null)
            {
            lowerMaxKeySize(maxValueSizeObj.longValue(), "the settings");
            }
        this.trustAllCertificates = Boolean.TRUE.equals(settings.getBoolean(KubernetesFabric8Features.TRUST_ALL_CERTIFICATES));
        }

    /**
     * KUBERNETES_MAX_VALUE_SIZE may only be lowered, from any source, code included (MLIB-180): a value above the
     * current one (at most the 1 MiB ceiling) is ignored with a WARNING. (The field keeps its old name.)
     */
    void lowerMaxKeySize(long requested, String source)
        {
        if (requested > this.maxKeySize)
            {
            if (logger != null)
                { logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Features.MAX_VALUE_SIZE.name()+" = "+requested+" from "+source
                        +" ignored: it may only lower the limit ("+this.maxKeySize+" bytes)"); }
            return;
            }
        this.maxKeySize = Math.max(0L, requested);
        }

    long getMaxValueSize() { return maxKeySize; }

    /**
     * the connection from the bootstrap configuration; defaults from the module's schema (MLIB-183).
     *
     * @return false if a needed value is missing (the schema did not load); the storage then stays inactive
     */
    private boolean resolveSettingsFromConfiguration(Configuration config, String configName)
        {
        String endpoint = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.API_ENDPOINT, logger);
        Boolean allowInsecure = KubernetesFabric8Bootstrap.bool(config, KubernetesFabric8Bootstrap.ALLOW_INSECURE, logger);
        String tokenPath = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.TOKEN_PATH, logger);
        String namespacePath = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.NAMESPACE_PATH, logger);
        String caCertPath = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.CA_CERT_PATH, logger);
        if ((endpoint == null) || (allowInsecure == null) || (tokenPath == null) || (namespacePath == null) || (caCertPath == null))
            {
            logger.warn("KubernetesFabric8ConfigStorage inactive: settings missing in the bootstrap configuration '"+LogSafe.text(configName)
                    +"' (is the module's schema missing? see the SCHEMA_ERROR event)");
            return false;
            }
        this.apiEndpoint = endpoint; // trimmed: the https check and the client see the same value
        this.allowInsecureTransport = allowInsecure;
        this.saTokenPath = tokenPath;
        this.saNamespacePath = namespacePath;
        this.saCaCertPath = caCertPath;
        String ns = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.NAMESPACE, logger);
        this.namespace = ((ns != null) && !ns.isEmpty()) ? ns : null;
        this.readOwnPod = Boolean.TRUE.equals(KubernetesFabric8Bootstrap.bool(config, KubernetesFabric8Bootstrap.READ_OWN_POD, logger));
        String pod = KubernetesFabric8Bootstrap.string(config, KubernetesFabric8Bootstrap.POD_NAME, logger);
        this.podName = ((pod != null) && !pod.trim().isEmpty()) ? pod.trim() : null;
        return true;
        }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        // without a bootstrap context (unit tests), the values set beforehand are used
        if (bootstrapCtx != null)
            {
            String configName = context.getSettings().getString(KubernetesFabric8Features.BOOTSTRAP_CONFIG_NAME);
            if (!resolveSettingsFromConfiguration(KubernetesFabric8Bootstrap.read(bootstrapCtx, context.getSettings()), configName))
                { return; }
            }

        try
            {
            // Fabric8 client uses Jackson internally for JSON/YAML processing.
            // In some environments (like K8s sidecars or specific microservices),
            // ensure that the runtime classpath contains compatible Jackson versions.
            this.client = new KubernetesClientBuilder().withConfig(buildClientConfig()).build();
            logger.info("KubernetesFabric8ConfigStorage: API client initialized (endpoint: "+LogSafe.text(apiEndpoint)+", namespace: "+LogSafe.text(client.getNamespace())+")");
            }
        catch (Exception e)
            {
            logger.warn("KubernetesFabric8ConfigStorage: Failed to initialize API client: "+LogSafe.text(e.getMessage()));
            }
        publishFacts(bootstrapCtx);
        }

    /**
     * the facts this pod's environment tells (MLIB-158), as the native module does: the namespace as {@code tenant},
     * always (if known, not the fallback); with {@code readOwnPod}, role, node and host from the own pod.
     */
    private void publishFacts(BootstrapConfigContext bootstrapCtx)
        {
        if (bootstrapCtx == null)
            { return; } // unit tests without a factory
        ConfigFactsPublisher publisher;
        try
            { publisher = bootstrapCtx.getFactsPublisher(KubernetesFabric8Module.MODULE_ID); }
        catch (UnsupportedOperationException e)
            { return; }
        try
            {
            if (knownNamespace != null)
                { publisher.publish(ConfigFactKey.TENANT, knownNamespace, ConfigFact.Level.CLOUD, ConfigFact.Stability.STABLE); }
            if (readOwnPod)
                { publishPodFacts(publisher); }
            }
        catch (RuntimeException e)
            {
            logger.warn("KubernetesFabric8ConfigStorage: facts not published: "+LogSafe.text(String.valueOf(e.getMessage())));
            }
        }

    /** reads the own pod (one request at start, opt-in) and publishes role, node and host. The pod's content is never logged. */
    private void publishPodFacts(ConfigFactsPublisher publisher)
        {
        KubernetesClient c = client;
        if (c == null)
            {
            logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Bootstrap.READ_OWN_POD+" is set, but the API client is not available; no facts from the pod");
            return;
            }
        // the host fact (detected or asserted; in a pod the pod name), read before this storage publishes its own
        String name = (podName != null) ? podName : context.getFacts().get(ConfigFactKey.HOST).map(ConfigFact::getDisplayValue).orElse(null);
        if ((name == null) || (name.length() > 253) || !DNS1123_SUBDOMAIN.matcher(name).matches())
            {
            logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Bootstrap.READ_OWN_POD+": \""+LogSafe.text(String.valueOf(name))
                    +"\" is no pod name; set "+KubernetesFabric8Bootstrap.POD_NAME+" in the bootstrap configuration (e.g. from the downward API)");
            return;
            }
        String where = c.getNamespace()+"/"+name;
        try
            {
            io.fabric8.kubernetes.api.model.Pod pod = c.pods().inNamespace(c.getNamespace()).withName(name).get();
            if (pod == null)
                {
                logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Bootstrap.READ_OWN_POD+": pod "+LogSafe.text(where)+" not found; no facts from the pod");
                return;
                }
            Map<String, String> labels = (pod.getMetadata() != null) ? pod.getMetadata().getLabels() : null;
            String role = (labels == null) ? null : nonEmpty(labels.get("app.kubernetes.io/name"));
            if ((role == null) && (labels != null))
                { role = nonEmpty(labels.get("app")); }
            String node = (pod.getSpec() != null) ? nonEmpty(pod.getSpec().getNodeName()) : null;
            boolean statefulSet = (pod.getMetadata() != null) && (pod.getMetadata().getOwnerReferences() != null)
                    && pod.getMetadata().getOwnerReferences().stream().anyMatch(o->"StatefulSet".equals(o.getKind()));
            publisher.publish(ConfigFactKey.HOST, name, ConfigFact.Level.CLOUD, statefulSet ? ConfigFact.Stability.STABLE : ConfigFact.Stability.EPHEMERAL);
            if (node != null)
                { publisher.publish(ConfigFactKey.NODE, node, ConfigFact.Level.CLOUD, ConfigFact.Stability.EPHEMERAL); }
            if (role != null)
                { publisher.publish(ConfigFactKey.ROLE, role, ConfigFact.Level.CLOUD, ConfigFact.Stability.STABLE); }
            }
        catch (KubernetesClientException e)
            {
            int code = e.getCode();
            logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Bootstrap.READ_OWN_POD+": reading pod "+LogSafe.text(where)+" gave HTTP "+code
                    +((code == 401 || code == 403) ? "; the ServiceAccount needs RBAC get on pods in namespace "+LogSafe.text(c.getNamespace()) : "")
                    +"; no facts from the pod");
            }
        catch (RuntimeException e) // the pod's spec may hold environment values: name the type only
            {
            logger.warn("KubernetesFabric8ConfigStorage: "+KubernetesFabric8Bootstrap.READ_OWN_POD+": reading pod "+LogSafe.text(where)+" failed ("
                    +e.getClass().getSimpleName()+"); no facts from the pod");
            }
        }

    private static String nonEmpty(String s)
        {
        return ((s == null) || s.isEmpty()) ? null : s;
        }

    /** a pod name is an RFC 1123 subdomain */
    private static final java.util.regex.Pattern DNS1123_SUBDOMAIN = java.util.regex.Pattern.compile("[a-z0-9]([-a-z0-9]*[a-z0-9])?(\\.[a-z0-9]([-a-z0-9]*[a-z0-9])?)*");

    /**
     * the client configuration, from this module's settings only.
     * Fabric8's auto-configuration (kubeconfig file, environment variables, system properties) is not used:
     * it could direct the ServiceAccount token to an endpoint nobody configured for this module.
     * The token is sent only over https, unless ALLOW_INSECURE_TRANSPORT is set.
     */
    Config buildClientConfig()
        {
        ConfigBuilder builder = new ConfigBuilder(Config.empty()).withMasterUrl(apiEndpoint);
        String ns = namespace;
        if ((ns != null) && !isValidNamespace(ns))
            {
            logger.warn("KubernetesFabric8ConfigStorage: ignoring invalid namespace \""+LogSafe.text(ns)+"\" from the bootstrap configuration");
            ns = null;
            }
        if (ns == null)
            {
            ns = readTrimmedFile(saNamespacePath);
            if ((ns != null) && !ns.isEmpty() && !isValidNamespace(ns))
                {
                logger.warn("KubernetesFabric8ConfigStorage: ignoring invalid namespace \""+LogSafe.text(ns)+"\" from "+LogSafe.text(saNamespacePath));
                ns = null;
                }
            }
        knownNamespace = ((ns != null) && !ns.isEmpty()) ? ns : null;
        builder.withNamespace((knownNamespace != null) ? knownNamespace : FALLBACK_NAMESPACE);
        File caCert = (saCaCertPath != null) ? new File(saCaCertPath) : null;
        if ((caCert != null) && caCert.isFile())
            {
            builder.withCaCertFile(caCert.getAbsolutePath());
            }
        else if (trustAllCertificates)
            {
            // for mock servers with a self-signed certificate and no CA file; only with the code-only opt-in
            logger.warn("KubernetesFabric8ConfigStorage: certificate checks are off ("+KubernetesFabric8Features.TRUST_ALL_CERTIFICATES.name()+"); tests only.");
            builder.withTrustCerts(true);
            }
        if (TransportSecurity.isSecure(apiEndpoint) || allowInsecureTransport)
            {
            // read at every request: projected tokens are rotated by the kubelet
            builder.withOauthTokenProvider(()->readTrimmedFile(saTokenPath));
            }
        else
            {
            logger.warn("KubernetesFabric8ConfigStorage: the API endpoint is not https ("+LogSafe.text(apiEndpoint)+"); the ServiceAccount token is not sent. "
                    +"Set "+KubernetesFabric8Bootstrap.ALLOW_INSECURE+"=true in the bootstrap configuration to allow it (development only).");
            }
        return builder.build();
        }

    /** namespace when neither the bootstrap configuration nor the ServiceAccount names one, as in the native module. */
    private static final String FALLBACK_NAMESPACE = "default";

    private static final java.util.regex.Pattern DNS1123_LABEL = java.util.regex.Pattern.compile("[a-z0-9]([-a-z0-9]*[a-z0-9])?");

    /** a namespace is an RFC 1123 label, as in the native module. */
    static boolean isValidNamespace(String namespace)
        {
        return (namespace != null) && (namespace.length() <= 63) && DNS1123_LABEL.matcher(namespace).matches();
        }


    private String readTrimmedFile(String path)
        {
        if (path == null)
            { return null; }
        File file = new File(path);
        if (!file.isFile())
            { return null; }
        try
            {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
            }
        catch (IOException e)
            {
            logger.warn("KubernetesFabric8ConfigStorage: Failed to read "+LogSafe.text(path)+": "+LogSafe.text(e.getMessage()));
            return null;
            }
        }

    // for tests
    KubernetesClient getClient()
        {
        return client;
        }


    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg)
        {
        if (client == null || possibleSource.getStorage() != this)
            {
            return;
            }

        Object handle = possibleSource.getHandle();
        if (handle == null) return;

        K8sResourceSpec spec = K8sResourceSpec.parse(handle.toString(), client.getNamespace());
        if (spec == null)
            {
            logger.warn("KubernetesFabric8ConfigStorage: Invalid resource spec: "+LogSafe.text(handle));
            return;
            }

        try
            {
            if ("configmap".equalsIgnoreCase(spec.kind))
                {
                ConfigMap cm = client.configMaps().inNamespace(spec.namespace).withName(spec.name).get();
                remember(spec, cm); // null: deleted, its values go
                retryDelay.remove(spec.toString());
                if (cm != null && (cm.getData() != null || cm.getBinaryData() != null))
                    {
                    addConfigMapLayers(cm, spec, possibleSource, layeredCfg);
                    }
                ensureWatch(spec.namespace, spec.kind, spec.name, (cm == null) ? null : cm.getMetadata().getResourceVersion());
                }
            else if ("secret".equalsIgnoreCase(spec.kind))
                {
                Secret secret = client.secrets().inNamespace(spec.namespace).withName(spec.name).get();
                retryDelay.remove(spec.toString());
                if (secret == null || secret.getData() == null)
                    {
                    remember(spec, null); // deleted, or empty: its values go
                    // watched also when missing, so its creation is noticed
                    ensureWatch(spec.namespace, spec.kind, spec.name, (secret == null) ? null : secret.getMetadata().getResourceVersion());
                    }
                else
                    {
                    Map<String, byte[]> filteredData = new HashMap<>();
                    for (Map.Entry<String, String> entry : secret.getData().entrySet())
                        {
                        // Secret data comes Base64-encoded, as the API returns it (stringData is write-only).
                        // Before 0.9.0 the encoded text was taken as the value (MLIB-160).
                        if (entry.getValue() == null)
                            { continue; }
                        byte[] decoded;
                        try
                            { decoded = Base64.getMimeDecoder().decode(entry.getValue()); }
                        catch (IllegalArgumentException e)
                            {
                            logger.warn("KubernetesFabric8ConfigStorage: Skipping key "+LogSafe.text(entry.getKey())+" in Secret "+LogSafe.text(spec)+": not valid Base64");
                            continue;
                            }
                        if (decoded.length > maxKeySize)
                            {
                            java.util.Arrays.fill(decoded, (byte) 0);
                            logger.warn("KubernetesFabric8ConfigStorage: Skipping key "+LogSafe.text(entry.getKey())+" in Secret "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                            continue;
                            }
                        filteredData.put(entry.getKey(), decoded);
                        }
                    remember(spec, filteredData);
                    layeredCfg.add(new KubernetesSecretLayer(context, possibleSource, filteredData), possibleSource);
                    ensureWatch(spec.namespace, spec.kind, spec.name, secret.getMetadata().getResourceVersion());
                    }
                }
            }
        catch (Exception e)
            {
            // for a Secret, the error type only: the client's message may quote the response (as the native module)
            String detail = "secret".equalsIgnoreCase(spec.kind) ? e.getClass().getSimpleName() : LogSafe.text(e.getMessage());
            String message = "KubernetesFabric8ConfigStorage: Failed to fetch "+LogSafe.text(spec)+": "+detail;
            int code = (e instanceof KubernetesClientException) ? ((KubernetesClientException) e).getCode() : 0;
            if ((code == 401) || (code == 403))
                {
                remember(spec, null); // access refused: an answer, not an outage; the values go
                EventRecorder.recordSourceUnavailable(context, possibleSource, "KUBERNETES_READ_FAILED", message);
                }
            else
                { keepValuesReadBefore(spec, possibleSource, layeredCfg, message); }
            readAgainLater(spec.toString());
            }
        }

    /** a read that fails keeps what was read before, as before 0.9.1, when nothing was read again; reported. */
    @SuppressWarnings("unchecked")
    private void keepValuesReadBefore(K8sResourceSpec spec, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg, String message)
        {
        Object previous;
        synchronized (lastRead)
            {
            previous = lastRead.get(spec.toString());
            if (previous instanceof Map)
                { previous = deepCopy((Map<String, byte[]>) previous); }
            }
        EventRecorder.recordSourceUnavailable(context, location, "KUBERNETES_READ_FAILED",
                message+((previous != null) ? "; the values read before stay in use" : ""));
        if (previous instanceof ConfigMap)
            { addConfigMapLayers((ConfigMap) previous, spec, location, layeredCfg); }
        else if (previous instanceof Map)
            { layeredCfg.add(new KubernetesSecretLayer(context, location, (Map<String, byte[]>) previous), location); }
        }

    /** keep what was read (a ConfigMap, or a copy of a Secret's data), wiping a Secret's data kept before; null forgets it. */
    @SuppressWarnings("unchecked")
    private void remember(K8sResourceSpec spec, Object read)
        {
        Object old;
        synchronized (lastRead)
            {
            Object kept = (read instanceof Map) ? deepCopy((Map<String, byte[]>) read) : read;
            old = (kept == null) ? lastRead.remove(spec.toString()) : lastRead.put(spec.toString(), kept);
            }
        if (old instanceof Map)
            { wipe((Map<String, byte[]>) old); }
        }

    private static Map<String, byte[]> deepCopy(Map<String, byte[]> data)
        {
        Map<String, byte[]> copy = new HashMap<>();
        data.forEach((k, v)->copy.put(k, (v == null) ? null : v.clone()));
        return copy;
        }

    private static void wipe(Map<String, byte[]> data)
        {
        data.values().forEach(b->{ if (b != null) Arrays.fill(b, (byte) 0); });
        }

    @SuppressWarnings("unchecked")
    private static void wipeKept(Object kept)
        { wipe((Map<String, byte[]>) kept); }

    /** the resource is due for a read after a delay that doubles with each failure, 1 s to 60 s. */
    private void readAgainLater(String resource)
        {
        long delay = retryDelay.merge(resource, RETRY_DELAY_MIN_MS, (old, ignored)->Math.min(old*2, RETRY_DELAY_MAX_MS));
        readAgainAt.put(resource, System.currentTimeMillis()+delay);
        }

    /** format IDs of mConfigFormatRawFile; their layers have no keys of their own (as in the JDK-client module). */
    static final Set<String> RAW_FORMAT_IDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("text_file", "binary_file")));

    /**
     * the file format for a ConfigMap key by its extension, e.g. "app.yaml" -> the YAML format; the same rule as the
     * JDK-client module (MLIB-160: before 0.9.0 this module took such a key as one string).
     *
     * @return the format, or null if the key has no extension or no structured format claims it
     */
    static ConfigFileFormatInterface findFormatForKey(String key, Collection<ConfigFormatInterface> formats)
        {
        int lastDot = key.lastIndexOf('.');
        if (lastDot <= 0 || lastDot == key.length()-1)
            { return null; }
        String extension = key.substring(lastDot); // with the dot
        for (ConfigFormatInterface fmt : formats)
            {
            if (fmt instanceof ConfigFileFormatInterface
                    && !RAW_FORMAT_IDS.contains(fmt.getFormatID())
                    && ((ConfigFileFormatInterface) fmt).getFilenameExtensions().contains(extension))
                { return (ConfigFileFormatInterface) fmt; }
            }
        return null;
        }

    /**
     * a ConfigMap read as the JDK-client module reads it (MLIB-160): {@code binaryData} as binary entries, a key with
     * a structured format's extension parsed with that format, every other key one text entry. Values over the size
     * limit are skipped, counted in bytes.
     */
    private void addConfigMapLayers(ConfigMap cm, K8sResourceSpec spec, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        Map<String, String> binaryData = cm.getBinaryData();
        if (binaryData != null)
            {
            for (Map.Entry<String, String> entry : binaryData.entrySet())
                {
                if (entry.getValue() == null)
                    { continue; }
                byte[] decoded;
                try
                    { decoded = Base64.getMimeDecoder().decode(entry.getValue()); }
                catch (IllegalArgumentException e)
                    {
                    logger.warn("KubernetesFabric8ConfigStorage: Skipping binary key "+LogSafe.text(entry.getKey())+" in ConfigMap "+LogSafe.text(spec)+": not valid Base64");
                    continue;
                    }
                if (decoded.length > maxKeySize)
                    {
                    logger.warn("KubernetesFabric8ConfigStorage: Skipping binary key "+LogSafe.text(entry.getKey())+" in ConfigMap "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                    continue;
                    }
                layeredCfg.add(KubernetesConfigLayer.ofBytes(context, location, entry.getKey(), decoded), location);
                }
            }
        Map<String, String> data = cm.getData();
        if (data == null)
            { return; }
        Map<String, String> plain = new HashMap<>();
        Collection<ConfigFormatInterface> formats = context.getConfigFormats().values();
        for (Map.Entry<String, String> entry : data.entrySet())
            {
            if (entry.getValue() == null)
                { continue; }
            byte[] content = entry.getValue().getBytes(StandardCharsets.UTF_8);
            // the limit counts bytes, as for Secrets and the native module, not characters
            if (content.length > maxKeySize)
                {
                logger.warn("KubernetesFabric8ConfigStorage: Skipping key "+LogSafe.text(entry.getKey())+" in ConfigMap "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                continue;
                }
            ConfigFileFormatInterface format = findFormatForKey(entry.getKey(), formats);
            if (format == null)
                {
                plain.put(entry.getKey(), entry.getValue());
                continue;
                }
            try (InputStream is = new ByteArrayInputStream(content))
                {
                layeredCfg.add(format.readStream(is, location.child(format, null)), location);
                }
            catch (ConfigParseException e)
                {
                ParseProblemReporter.report(e, location, layeredCfg, false);
                }
            catch (IOException e)
                {
                logger.warn("KubernetesFabric8ConfigStorage: Failed to parse entry "+LogSafe.text(entry.getKey())+" with format "+format.getFormatID()+": "+LogSafe.text(e.getMessage()));
                }
            }
        if (!plain.isEmpty())
            { layeredCfg.add(new KubernetesConfigLayer(context, location, plain), location); }
        }

    /**
     * the client reconnects a watch by itself; it closes it with a cause when it gives up (e.g. "410 Gone"). Then the
     * resource is read anew after a delay, which watches it again; before 0.9.1 it stayed unwatched until a
     * configuration using it was opened again. Without a cause, the watch was closed by us.
     */
    private void onWatchClose(String watchKey, WatcherException cause)
        {
        watches.remove(watchKey);
        if ((cause == null) || closing)
            { return; }
        logger.warn("KubernetesFabric8ConfigStorage: Watch closed for "+LogSafe.text(watchKey)+" due to error: "+LogSafe.text(cause.getMessage())
                +"; it is read again and watched anew");
        readAgainLater(watchKey);
        }

    /** a change counts for ADDED, MODIFIED, DELETED; not for BOOKMARK or ERROR */
    private void onWatchEvent(String watchKey, Watcher.Action action)
        {
        if ((action == Watcher.Action.ADDED) || (action == Watcher.Action.MODIFIED) || (action == Watcher.Action.DELETED))
            {
            logger.info("KubernetesFabric8ConfigStorage: Change detected for "+LogSafe.text(watchKey)+" ("+action+")");
            changedResources.add(watchKey);
            }
        }

    /**
     * watch a resource, from the given resource version on, so the current state is not reported as a change.
     *
     * @param resourceVersion the version read; null to start from the current state (a resource not there)
     */
    private void ensureWatch(String namespace, String kind, String name, String resourceVersion)
        {
        KubernetesClient c = this.client;
        if (c == null || closing) return;
        String watchKey = namespace+"/"+kind+"/"+name;
        if (watches.containsKey(watchKey)) return;

        try
            {
            Watch watch = null;
            if ("configmap".equalsIgnoreCase(kind))
                {
                Watcher<ConfigMap> watcher = new Watcher<ConfigMap>()
                {
                    @Override
                    public void eventReceived(Action action, ConfigMap resource) { onWatchEvent(watchKey, action); }

                    @Override
                    public void onClose(WatcherException cause) { onWatchClose(watchKey, cause); }
                };
                watch = (resourceVersion != null)
                        ? c.configMaps().inNamespace(namespace).withName(name).watch(resourceVersion, watcher)
                        : c.configMaps().inNamespace(namespace).withName(name).watch(watcher);
                }
            else if ("secret".equalsIgnoreCase(kind))
                {
                Watcher<Secret> watcher = new Watcher<Secret>()
                {
                    @Override
                    public void eventReceived(Action action, Secret resource) { onWatchEvent(watchKey, action); }

                    @Override
                    public void onClose(WatcherException cause) { onWatchClose(watchKey, cause); }
                };
                watch = (resourceVersion != null)
                        ? c.secrets().inNamespace(namespace).withName(name).watch(resourceVersion, watcher)
                        : c.secrets().inNamespace(namespace).withName(name).watch(watcher);
                }
            if (watch != null)
                { watches.put(watchKey, watch); }
            }
        catch (Exception e)
            {
            logger.warn("KubernetesFabric8ConfigStorage: Failed to start watch for "+LogSafe.text(watchKey)+": "+LogSafe.text(e.getMessage())
                    +"; reading it again from time to time instead");
            readAgainLater(watchKey);
            }
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configSchema, LayeredConfigurationInterface layeredConfiguration)
        {
        if (location.getStorage() != this)
            {
            return null;
            }

        // Handle specialized creation logic if needed
        return null;
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        return Collections.emptySet();
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        String resource = resourceOf(storageInstanceHandle);
        if (resource == null)
            { return false; }
        if (changedResources.remove(resource))
            { return true; } // a watch reported a change
        Long due = readAgainAt.get(resource);
        if ((due != null) && (System.currentTimeMillis() >= due))
            {
            readAgainAt.remove(resource, due);
            return true; // the watch was given up, or a read failed: read anew (which watches again)
            }
        return false;
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        String resource = resourceOf(storageInstanceHandle);
        if (resource != null)
            { changedResources.add(resource); }
        }

    /** @return the resource a location handle names, as "ns/kind/name"; null if it names none */
    private String resourceOf(Object handle)
        {
        KubernetesClient c = this.client;
        if ((handle == null) || (c == null))
            { return null; }
        K8sResourceSpec spec = K8sResourceSpec.parse(handle.toString(), c.getNamespace());
        return (spec == null) ? null : spec.toString();
        }

    @Override
    public void close()
        {
        closing = true; // first: a watch closing now starts no new read
        synchronized (lastRead)
            {
            for (Object kept : lastRead.values())
                {
                if (kept instanceof Map)
                    { wipeKept(kept); }
                }
            lastRead.clear();
            }
        for (Watch watch : watches.values())
            {
            try { watch.close(); } catch (Exception ignored) { }
            }
        watches.clear();

        if (client != null)
            {
            try { client.close(); } catch (Exception ignored) { }
            client = null;
            }
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    private static class KubernetesConfigLayer extends InMemoryLayer
    {
        public KubernetesConfigLayer(ConfigFactoryContext ctx, ConfigStorageLocation location, Map<String, String> data)
            {
            super(ctx, location, location.getScope());
            if (data != null)
                {
                for (Map.Entry<String, String> entry : data.entrySet())
                    {
                    putEntry(entry.getKey(), new GenericConfigEntryLeaf(entry.getKey(), entry.getValue(), ConfigEntryType.STRING, ConfigEntryMetadata.ofLayer(this)));
                    }
                }
            }

        /** one binary entry, from a ConfigMap's {@code binaryData}. */
        static KubernetesConfigLayer ofBytes(ConfigFactoryContext ctx, ConfigStorageLocation location, String key, byte[] value)
            {
            KubernetesConfigLayer layer = new KubernetesConfigLayer(ctx, location, null);
            layer.putEntry(key, new GenericConfigEntryLeaf(key, value, ConfigEntryType.BYTES, ConfigEntryMetadata.ofLayer(layer)));
            return layer;
            }
    }

    private static class KubernetesSecretLayer implements ConfigLayerInterface
    {
        private final ConfigFactoryContext context;
        private final ConfigStorageLocation               location;
        /** decoded values; wiped by {@link #erase()} when the factory closes. */
        private final Map<String, byte[]>          data;

        public KubernetesSecretLayer(ConfigFactoryContext context, ConfigStorageLocation location, Map<String, byte[]> data)
            {
            this.context = context;
            this.location = location;
            this.data = data != null ? new HashMap<>(data) : Collections.emptyMap();
            }

        @Override
        public ConfigEntry getEntry(String hierarchicalKey)
            {
            byte[] value = data.get(hierarchicalKey);
            if (value == null) return null;
            SecretValue secretValue = new BasicSecretValue(value, SecretType.PLAIN_TEXT); // copies
            return new SecretConfigEntryLeaf(hierarchicalKey, secretValue, ConfigEntryMetadata.ofLayer(this));
            }

        @Override
        public void erase()
            {
            for (byte[] buffer : data.values())
                {
                if (buffer != null)
                    { java.util.Arrays.fill(buffer, (byte) 0); }
                }
            }

        @Override
        public boolean isWriteable() { return false; }

        @Override
        public boolean isEmpty() { return data.isEmpty(); }

        @Override
        public ConfigScope getScope() { return location.getScope(); }

        @Override
        public void writeEntry(ConfigEntry entryToWrite) { throw new UnsupportedOperationException(); }

        @Override
        public int flush() { return 0; }

        @Override
        public ConfigStorageLocation getLocation() { return location; }

        @Override
        public int compareTo(ConfigLayerInterface o)
            {
            if (o == null) return 1;
            return getScope().compareTo(o.getScope());
            }

        @Override
        public Iterator<String> tryToGetKeyIterator() { return data.keySet().iterator(); }

        @Override
        public String toString()
            {
            return "KubernetesSecretLayer{location="+location+", entries="+data.size()+"}";
            }
    }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        // Example: kubernetes://namespace/configmap/name#key
        Object handle = configLocation.getHandle();
        return URI.create("kubernetes://"+(handle != null ? handle.toString() : "unknown")+(key != null ? "/"+key : ""));
        }

    @Override
    public void updateBlobConfigurations(String sanitizedConfigName, ConfigStorageLocation location, BlobSink blobConfig)
        {
        if (client == null || location.getStorage() != this)
            {
            return;
            }

        Object handle = location.getHandle();
        if (handle == null) return;

        K8sResourceSpec spec = K8sResourceSpec.parse(handle.toString(), client.getNamespace());
        if (spec == null) return;

        try
            {
            if ("configmap".equalsIgnoreCase(spec.kind))
                {
                ConfigMap cm = client.configMaps().inNamespace(spec.namespace).withName(spec.name).get();
                if (cm != null)
                    {
                    Map<String, String> binaryData = cm.getBinaryData();
                    if (binaryData != null)
                        {
                        for (Map.Entry<String, String> entry : binaryData.entrySet())
                            {
                            // Binary data in fabric8 is base64 encoded strings
                            byte[] decoded = Base64.getDecoder().decode(entry.getValue());
                            if (decoded.length > maxKeySize)
                                {
                                logger.warn("KubernetesFabric8ConfigStorage: Skipping binary key "+LogSafe.text(entry.getKey())+" in ConfigMap "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                                continue;
                                }
                            blobConfig.addBytes(location, decoded);
                            }
                        }
                    Map<String, String> data = cm.getData();
                    if (data != null)
                        {
                        for (Map.Entry<String, String> entry : data.entrySet())
                            {
                            byte[] bytes = entry.getValue().getBytes(StandardCharsets.UTF_8);
                            if (bytes.length > maxKeySize)
                                {
                                logger.warn("KubernetesFabric8ConfigStorage: Skipping key "+LogSafe.text(entry.getKey())+" in ConfigMap "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                                continue;
                                }
                            blobConfig.addBytes(location, bytes);
                            }
                        }
                    }
                }
            else if ("secret".equalsIgnoreCase(spec.kind))
                {
                Secret secret = client.secrets().inNamespace(spec.namespace).withName(spec.name).get();
                if (secret != null && secret.getData() != null)
                    {
                    for (Map.Entry<String, String> entry : secret.getData().entrySet())
                        {
                        // Fabric8 getData() returns base64 encoded strings for Secrets
                        byte[] decoded = Base64.getDecoder().decode(entry.getValue());
                        if (decoded.length > maxKeySize)
                            {
                            logger.warn("KubernetesFabric8ConfigStorage: Skipping secret key "+LogSafe.text(entry.getKey())+" in Secret "+LogSafe.text(spec)+" because it exceeds maxKeySize ("+maxKeySize+")");
                            continue;
                            }
                        blobConfig.addBytes(location, decoded);
                        }
                    }
                }
            }
        catch (Exception e)
            {
            logger.warn("KubernetesFabric8ConfigStorage: Failed to fetch binary data for "+LogSafe.text(spec)+": "+LogSafe.text(e.getMessage()));
            }
        }

    @Override
    public boolean isPreferredTestLocation(ConfigStorageLocation location)
        {
        return false;
        }
    private static final class K8sResourceSpec
    {
        final String namespace;
        final String kind;
        final String name;

        K8sResourceSpec(String namespace, String kind, String name)
            {
            this.namespace = namespace;
            this.kind = kind;
            this.name = name;
            }

        static K8sResourceSpec parse(String resourceSpec, String defaultNamespace)
            {
            String[] parts = resourceSpec.split("/");
            if (parts.length == 3)
                {
                return new K8sResourceSpec(parts[0], parts[1], parts[2]);
                }
            else if (parts.length == 2)
                {
                return new K8sResourceSpec(defaultNamespace, parts[0], parts[1]);
                }
            return null;
            }

        @Override
        public String toString()
            {
            return namespace + "/" + kind + "/" + name;
            }
    }
}
