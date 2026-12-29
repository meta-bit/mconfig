package org.metabit.platform.support.config.impl.source.kubernetes;

import org.metabit.library.format.json.JsonStreamParser;
import org.metabit.platform.support.config.source.kubernetes.KubernetesFeatures;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.ParseProblemReporter;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.spi.TransportSecurity;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.spi.InMemoryLayer;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Lightweight Kubernetes configuration storage module for mConfig.
 * Uses JDK 11 HttpClient and zero external dependencies.
 */
public class KubernetesConfigStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "kubernetes";
    /** the storage of the mounted ConfigMap volumes, contributed by this module (MLIB-169). */
    static final String MOUNTS_STORAGE_ID = "kubernetes-mounts";
    /** the storage of the mounted Secret volumes, contributed by this module (MLIB-180). */
    static final String SECRET_MOUNTS_STORAGE_ID = "kubernetes-secret-mounts";

    private static final String API_V1_NAMESPACES    = "/api/v1/namespaces/";
    private static final String CONFIGMAPS           = "/configmaps/";
    private static final String SECRETS              = "/secrets/";
    private static final String WATCH_PARAMS         = "?watch=true&fieldSelector=metadata.name=";

    private static final String HEADER_AUTHORIZATION = "Authorization";
    private static final String AUTH_BEARER_PREFIX   = "Bearer ";

    /** namespace when neither the bootstrap configuration nor the ServiceAccount names one. */
    private static final String FALLBACK_NAMESPACE = "default";

    private          ConfigFactoryContext         context;
    private          ConfigLoggingInterface       logger;
    private volatile java.net.http.HttpClient     httpClient; // null once closed; read by the watch threads
    private final    Map<String, WatchHandle>     watches = new ConcurrentHashMap<>();
    // per resource ("ns/kind/name"), since 0.9.1; one flag for all before, taken by whichever location asked first
    private final    Set<String>                  changedResources = ConcurrentHashMap.newKeySet(); // a watch reported a change
    private final    Map<String, Long>            readAgainAt      = new ConcurrentHashMap<>(); // watch lost or read failed: when to read anew
    private final    Map<String, Long>            retryDelay       = new ConcurrentHashMap<>(); // current backoff, ms
    private final    Map<String, K8sResourceData> lastRead         = new HashMap<>(); // a copy, for a read that fails (guarded by itself)
    private static final long                     RETRY_DELAY_MIN_MS = 1000;
    private static final long                     RETRY_DELAY_MAX_MS = 60_000;

    private          long                       maxValueSize = KubernetesFeatures.MAX_VALUE_SIZE_CEILING;
    private          String                     namespace   = FALLBACK_NAMESPACE;
    private          String                     apiEndpoint; // all from the bootstrap configuration (postInit)
    private volatile byte[]                     token;
    private          boolean                    allowInsecureTransport = false;
    private          boolean                    trustAllCertificates   = false; // code only; never from the bootstrap configuration
    private          boolean                    trustAllInstalled      = false;
    private          boolean                    tokenTransportAllowed  = false;
    private          java.nio.file.WatchService tokenWatchService;
    private          Thread                     tokenWatchThread;

    private String       configuredNamespace; // the bootstrap configuration's "namespace"; null: from the ServiceAccount
    private boolean      namespaceKnown;      // configured or read from the ServiceAccount, not the fallback "default"
    private boolean      readOwnPod;          // bootstrap "readOwnPod" (MLIB-158)
    private String       podName;             // bootstrap "podName"; null: the host name
    private String       saTokenPath;
    private String       saNamespacePath;
    private String       saCaCertPath;

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    /**
     * in a pod (the standard ServiceAccount token is present), or with BYPASS_TEST; never in test mode without it. Also the test() of
     * the kubernetes-mounts storage: mounted volumes are read where the API storage would run, as before 0.9.0.
     *
     * @param settings the factory's settings
     * @param logger   the factory's logger
     * @return true if Kubernetes storages may run here
     */
    static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        if (Boolean.TRUE.equals(settings.getBoolean(KubernetesFeatures.BYPASS_TEST)))
            {
            return true;
            }

        // If in test mode, and not bypassed, we disable the API client to prevent accidental network calls.
        if (Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)))
            {
            logger.debug("Kubernetes: TEST_MODE active without BYPASS_TEST, disabling API client.");
            return false;
            }

        // in a pod: the standard ServiceAccount token. Fixed, since no configuration can be read yet (MLIB-183)
        boolean exists = new File(KubernetesBootstrap.STANDARD_SA_TOKEN_PATH).exists();
        if (!exists)
            {
            logger.debug("Kubernetes: ServiceAccount token not found at "+KubernetesBootstrap.STANDARD_SA_TOKEN_PATH+", disabling storage.");
            }
        return exists;
        }

    @Override
    public boolean init(ConfigFactoryContext context)
        {
        this.context = context;
        this.logger = context.getLogger();

        resolveSettingsFromFactorySettings(context.getSettings());
        // the mounted volumes are read by the kubernetes-mounts storage, which finds them itself (KubernetesMountPoints)
        return true;
        }

    /** the module-wide settings; everything else comes from the bootstrap configuration. */
    private void resolveSettingsFromFactorySettings(FactorySettings settings)
        {
        // NUMBER feature: getObject() accepts SPECIAL_CLASS features only, so getInteger(); never above the ceiling
        Integer maxValueSizeVal = settings.getInteger(KubernetesFeatures.MAX_VALUE_SIZE);
        if (maxValueSizeVal != null)
            {
            lowerMaxValueSize(maxValueSizeVal.longValue(), "the settings");
            }
        this.trustAllCertificates = Boolean.TRUE.equals(settings.getBoolean(KubernetesFeatures.TRUST_ALL_CERTIFICATES));
        }

    /**
     * the connection from the bootstrap configuration; defaults from the module's schema (MLIB-183).
     *
     * @return false if a needed value is missing (the schema did not load); the storage then stays inactive
     */
    private boolean resolveSettingsFromConfiguration(Configuration config, String configName)
        {
        String endpoint = KubernetesBootstrap.string(config, KubernetesBootstrap.API_ENDPOINT, logger);
        Boolean allowInsecure = KubernetesBootstrap.bool(config, KubernetesBootstrap.ALLOW_INSECURE, logger);
        String tokenPath = KubernetesBootstrap.string(config, KubernetesBootstrap.TOKEN_PATH, logger);
        String namespacePath = KubernetesBootstrap.string(config, KubernetesBootstrap.NAMESPACE_PATH, logger);
        String caCertPath = KubernetesBootstrap.string(config, KubernetesBootstrap.CA_CERT_PATH, logger);
        if ((endpoint == null) || (allowInsecure == null) || (tokenPath == null) || (namespacePath == null) || (caCertPath == null))
            {
            logger.warn("Kubernetes storage inactive: settings missing in the bootstrap configuration '"+LogSafe.text(configName)
                    +"' (is the module's schema missing? see the SCHEMA_ERROR event)");
            return false;
            }
        this.apiEndpoint = endpoint;
        this.allowInsecureTransport = allowInsecure;
        this.saTokenPath = tokenPath;
        this.saNamespacePath = namespacePath;
        this.saCaCertPath = caCertPath;
        String ns = KubernetesBootstrap.string(config, KubernetesBootstrap.NAMESPACE, logger);
        this.configuredNamespace = ((ns != null) && !ns.isEmpty()) ? ns : null;
        this.readOwnPod = Boolean.TRUE.equals(KubernetesBootstrap.bool(config, KubernetesBootstrap.READ_OWN_POD, logger));
        String pod = KubernetesBootstrap.string(config, KubernetesBootstrap.POD_NAME, logger);
        this.podName = ((pod != null) && !pod.trim().isEmpty()) ? pod.trim() : null;
        return true;
        }

    /** the namespace for handles without one: the bootstrap configuration's, else the ServiceAccount's, else "default". */
    private void detectNamespace()
        {
        if (configuredNamespace != null)
            {
            if (isValidNamespace(configuredNamespace))
                {
                this.namespace = configuredNamespace;
                this.namespaceKnown = true;
                return;
                }
            logger.warn("Kubernetes: ignoring invalid namespace \""+LogSafe.text(configuredNamespace)+"\" from the bootstrap configuration");
            }
        if (saNamespacePath == null)
            { return; }
        File nsFile = new File(saNamespacePath);
        if (nsFile.exists())
            {
            try
                {
                String detected = Files.readString(nsFile.toPath()).trim();
                if (isValidNamespace(detected))
                    {
                    this.namespace = detected;
                    this.namespaceKnown = true;
                    }
                else
                    {
                    logger.warn("Kubernetes: ignoring invalid namespace \""+LogSafe.text(detected)+"\" from "+LogSafe.text(saNamespacePath)+"; using \""+this.namespace+"\"");
                    }
                }
            catch (IOException e)
                {
                logger.warn("Kubernetes: Failed to read namespace: "+LogSafe.text(e.getMessage()));
                }
            }
        }

    /**
     * the largest API response read for one ConfigMap or Secret: twice the request limit of etcd (1.5 MiB), which
     * bounds a stored object, to allow for JSON framing. The bound is enforced while reading (MLIB-180).
     */
    static final int MAX_RESPONSE_SIZE = 3*1024*1024;

    /** thrown when an API response is larger than {@link #MAX_RESPONSE_SIZE}. */
    static final class ResponseTooLargeException extends IOException
    {
        private static final long serialVersionUID = 1L;
        ResponseTooLargeException() { super("response too large"); }
    }

    /**
     * reads a response body, at most {@link #MAX_RESPONSE_SIZE} bytes, as UTF-8.
     *
     * @throws ResponseTooLargeException if the body is longer; nothing of it is kept
     * @throws IOException               if reading fails
     */
    static String readBoundedBody(HttpResponse<InputStream> response) throws IOException
        {
        try (InputStream in = response.body())
            {
            byte[] bytes = in.readNBytes(MAX_RESPONSE_SIZE+1);
            try
                {
                if (bytes.length > MAX_RESPONSE_SIZE)
                    { throw new ResponseTooLargeException(); }
                return new String(bytes, StandardCharsets.UTF_8);
                }
            finally
                { java.util.Arrays.fill(bytes, (byte) 0); } // may hold a Secret's (Base64) values
            }
        }

    /**
     * KUBERNETES_MAX_VALUE_SIZE may only be lowered, from any source, code included (MLIB-180): a value above the
     * current one (at most the 1 MiB ceiling) is ignored with a WARNING.
     */
    void lowerMaxValueSize(long requested, String source)
        {
        if (requested > this.maxValueSize)
            {
            if (logger != null) logger.warn("Kubernetes: "+KubernetesFeatures.MAX_VALUE_SIZE.name()+" = "+requested+" from "+source
                    +" ignored: it may only lower the limit ("+this.maxValueSize+" bytes)");
            return;
            }
        this.maxValueSize = Math.max(0L, requested);
        }

    long getMaxValueSize() { return maxValueSize; }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        if (httpClient != null) return;

        // without a bootstrap context (unit tests), the values set beforehand are used
        if (bootstrapCtx != null)
            {
            String configName = context.getSettings().getString(KubernetesFeatures.BOOTSTRAP_CONFIG_NAME);
            if (!resolveSettingsFromConfiguration(KubernetesBootstrap.read(bootstrapCtx, context.getSettings()), configName))
                { return; }
            }
        detectNamespace();

        // The ServiceAccount token is sent only over https, unless explicitly allowed.
        this.tokenTransportAllowed = TransportSecurity.isSecure(apiEndpoint) || allowInsecureTransport;
        if (!tokenTransportAllowed)
            {
            logger.warn("Kubernetes: the API endpoint is not https ("+LogSafe.text(apiEndpoint)+"); the ServiceAccount token is not sent. "
                    +"Set "+KubernetesBootstrap.ALLOW_INSECURE+"=true in the bootstrap configuration to allow it (development only).");
            }

        try
            {
            // Load token
            File tokenFile = new File(saTokenPath);
            if (tokenFile.exists())
                {
                this.token = readTokenFile(tokenFile);
                if (this.token != null)
                    {
                    logger.debug("Kubernetes: Loaded token from "+LogSafe.text(saTokenPath));
                    }
                }
            else
                {
                logger.debug("Kubernetes: Token file not found at "+LogSafe.text(saTokenPath));
                }

            HttpClient.Builder builder = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1);

            // Setup SSLContext with CA cert from saCaCertPath
            File caCertFile = new File(saCaCertPath);
            if (caCertFile.exists())
                {
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                X509Certificate caCert;
                try (InputStream is = Files.newInputStream(caCertFile.toPath()))
                    {
                    caCert = (X509Certificate) cf.generateCertificate(is);
                    }

                KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
                keyStore.load(null, null);
                keyStore.setCertificateEntry("ca", caCert);

                TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tmf.init(keyStore);

                SSLContext sslContext = SSLContext.getInstance("TLS");
                sslContext.init(null, tmf.getTrustManagers(), null);
                builder.sslContext(sslContext);
                }
            else if (trustAllCertificates)
                {
                // For mock servers with a self-signed certificate and no CA file: accept any server certificate.
                // Only with the code-only opt-in TRUST_ALL_CERTIFICATES; never from files, the environment,
                // the bootstrap configuration, or the endpoint's name.
                logger.warn("Kubernetes: certificate checks are off ("+KubernetesFeatures.TRUST_ALL_CERTIFICATES.name()+"); tests only.");
                trustAllInstalled = true;
                SSLContext sslContext = SSLContext.getInstance("TLS");
                sslContext.init(null, new TrustManager[] {
                        new X509TrustManager()
                        {
                            public X509Certificate[] getAcceptedIssuers() { return null; }

                            public void checkClientTrusted(X509Certificate[] certs, String authType) { }

                            public void checkServerTrusted(X509Certificate[] certs, String authType) { }
                        }
                }, new java.security.SecureRandom());
                builder.sslContext(sslContext);
                }

            this.httpClient = builder.build();
            logger.info("Kubernetes: HttpClient initialized (endpoint: "+LogSafe.text(apiEndpoint)+", namespace: "+LogSafe.text(namespace)+")");

            startTokenWatcher();
            }
        catch (Exception e)
            {
            logger.warn("Kubernetes: Failed to initialize HttpClient: "+LogSafe.text(e.getMessage()));
            }
        publishFacts(bootstrapCtx);
        }

    /**
     * the facts this pod's environment tells (MLIB-158): the namespace as {@code tenant}, always (if known, not the
     * fallback); with {@code readOwnPod}, role, node and host from the own pod.
     */
    private void publishFacts(BootstrapConfigContext bootstrapCtx)
        {
        if (bootstrapCtx == null)
            { return; } // unit tests without a factory
        ConfigFactsPublisher publisher;
        try
            { publisher = bootstrapCtx.getFactsPublisher(KubernetesModule.MODULE_ID); }
        catch (UnsupportedOperationException e)
            { return; } // a context that takes no facts
        try
            {
            if (namespaceKnown)
                { publisher.publish(ConfigFactKey.TENANT, namespace, ConfigFact.Level.CLOUD, ConfigFact.Stability.STABLE); }
            if (readOwnPod)
                { publishPodFacts(publisher); }
            }
        catch (RuntimeException e)
            {
            logger.warn("Kubernetes: facts not published: "+LogSafe.text(String.valueOf(e.getMessage())));
            }
        }

    /** reads the own pod (one request at start, opt-in) and publishes role, node and host. The pod's content is never logged. */
    private void publishPodFacts(ConfigFactsPublisher publisher)
        {
        if (httpClient == null)
            {
            logger.warn("Kubernetes: "+KubernetesBootstrap.READ_OWN_POD+" is set, but the API client is not available; no facts from the pod");
            return;
            }
        // the host fact (detected or asserted; in a pod the pod name), read before this storage publishes its own
        String name = (podName != null) ? podName : context.getFacts().get(ConfigFactKey.HOST).map(ConfigFact::getDisplayValue).orElse(null);
        if ((name == null) || (name.length() > 253) || !DNS1123_SUBDOMAIN.matcher(name).matches())
            {
            logger.warn("Kubernetes: "+KubernetesBootstrap.READ_OWN_POD+": \""+LogSafe.text(String.valueOf(name))+"\" is no pod name; set "
                    +KubernetesBootstrap.POD_NAME+" in the bootstrap configuration (e.g. from the downward API)");
            return;
            }
        try
            {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiEndpoint+API_V1_NAMESPACES+namespace+"/pods/"+name))
                    .timeout(java.time.Duration.ofSeconds(5))
                    .GET();
            addAuthorization(reqBuilder);
            HttpResponse<InputStream> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            String body = readBoundedBody(response);
            int status = response.statusCode();
            if (status != 200)
                {
                logger.warn("Kubernetes: "+KubernetesBootstrap.READ_OWN_POD+": reading pod "+LogSafe.text(namespace+"/"+name)+" gave HTTP "+status
                        +((status == 401 || status == 403) ? "; the ServiceAccount needs RBAC get on pods in namespace "+LogSafe.text(namespace) : "")
                        +"; no facts from the pod");
                return;
                }
            PodFacts pod = PodFacts.parse(body);
            publisher.publish(ConfigFactKey.HOST, name, ConfigFact.Level.CLOUD,
                    pod.statefulSet ? ConfigFact.Stability.STABLE : ConfigFact.Stability.EPHEMERAL);
            if (pod.node != null)
                { publisher.publish(ConfigFactKey.NODE, pod.node, ConfigFact.Level.CLOUD, ConfigFact.Stability.EPHEMERAL); }
            if (pod.role != null)
                { publisher.publish(ConfigFactKey.ROLE, pod.role, ConfigFact.Level.CLOUD, ConfigFact.Stability.STABLE); }
            }
        catch (InterruptedException e)
            {
            Thread.currentThread().interrupt();
            }
        catch (Exception e) // the pod's spec may hold environment values: name the type only
            {
            logger.warn("Kubernetes: "+KubernetesBootstrap.READ_OWN_POD+": reading pod "+LogSafe.text(namespace+"/"+name)+" failed ("
                    +e.getClass().getSimpleName()+"); no facts from the pod");
            }
        }

    private void addAuthorization(HttpRequest.Builder reqBuilder)
        {
        byte[] currentToken = this.token;
        if (currentToken != null && tokenTransportAllowed)
            {
            reqBuilder.header(HEADER_AUTHORIZATION, AUTH_BEARER_PREFIX+new String(currentToken, StandardCharsets.UTF_8));
            }
        }

    // Kubernetes naming rules: a namespace is an RFC 1123 label, a ConfigMap or Secret name an RFC 1123 subdomain.
    private static final java.util.regex.Pattern DNS1123_LABEL     = java.util.regex.Pattern.compile("[a-z0-9]([-a-z0-9]*[a-z0-9])?");
    private static final java.util.regex.Pattern DNS1123_SUBDOMAIN = java.util.regex.Pattern.compile("[a-z0-9]([-a-z0-9]*[a-z0-9])?(\\.[a-z0-9]([-a-z0-9]*[a-z0-9])?)*");

    static boolean isValidNamespace(String namespace)
        {
        return namespace != null && namespace.length() <= 63 && DNS1123_LABEL.matcher(namespace).matches();
        }

    static boolean isValidResourceName(String name)
        {
        return name != null && name.length() <= 253 && DNS1123_SUBDOMAIN.matcher(name).matches();
        }

    /** for tests: whether the HTTP client was built to accept any server certificate. */
    boolean trustsAllCertificates()
        {
        return trustAllInstalled;
        }


    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg)
        {
        if (httpClient == null || possibleSource.getStorage() != this)
            {
            return;
            }

        Object handle = possibleSource.getHandle();
        if (handle == null) return;

        K8sResourceSpec spec = K8sResourceSpec.parse(handle.toString(), this.namespace);
        if (spec == null)
            {
            logger.warn("Kubernetes: Invalid resource spec: "+LogSafe.text(handle));
            return;
            }

        String path;
        if ("configmap".equalsIgnoreCase(spec.kind))
            {
            path = API_V1_NAMESPACES+spec.namespace+CONFIGMAPS+spec.name;
            }
        else if ("secret".equalsIgnoreCase(spec.kind) || "secrets".equalsIgnoreCase(spec.kind))
            {
            path = API_V1_NAMESPACES+spec.namespace+SECRETS+spec.name;
            }
        else
            {
            logger.warn("Kubernetes: Unsupported resource kind: "+LogSafe.text(spec.kind));
            return;
            }

        boolean isSecretResource = "secret".equalsIgnoreCase(spec.kind) || "secrets".equalsIgnoreCase(spec.kind);
        try
            {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiEndpoint+path))
                    .GET();

            addAuthorization(reqBuilder);

            HttpResponse<InputStream> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            String body = readBoundedBody(response);
            int status = response.statusCode();

            if (status == 200)
                {
                K8sResourceData resourceData = parseK8sResponse(body, isSecretResource);
                remember(spec, resourceData);
                retryDelay.remove(spec.toString());
                processResourceData(resourceData, possibleSource, layeredCfg, isSecretResource);
                ensureWatch(spec.namespace, spec.kind, spec.name, resourceData.getResourceVersion());
                }
            else if (status == 404)
                {
                remember(spec, null); // deleted: its values go
                ensureWatch(spec.namespace, spec.kind, spec.name, null); // so its creation is noticed
                }
            else if (status == 401 || status == 403)
                {
                remember(spec, null); // access refused: an answer, not an outage; the values go
                readAgainLater(spec.toString());
                EventRecorder.recordSourceUnavailable(context, possibleSource, "KUBERNETES_READ_FAILED",
                        "Kubernetes: Failed to fetch "+LogSafe.text(spec)+" (HTTP "+status+"): "+LogSafe.text(body));
                }
            else
                {
                keepValuesReadBefore(spec, possibleSource, layeredCfg, isSecretResource, "KUBERNETES_READ_FAILED",
                        "Kubernetes: Failed to fetch "+LogSafe.text(spec)+" (HTTP "+status+"): "+LogSafe.text(body));
                }
            }
        catch (ResponseTooLargeException e)
            {
            keepValuesReadBefore(spec, possibleSource, layeredCfg, isSecretResource, "KUBERNETES_RESPONSE_TOO_LARGE",
                    "Kubernetes: response for "+LogSafe.text(spec)+" larger than "+MAX_RESPONSE_SIZE+" bytes; refused");
            }
        catch (Exception e)
            {
            // a failure while handling a Secret's response may quote its content; name the type only
            keepValuesReadBefore(spec, possibleSource, layeredCfg, isSecretResource, "KUBERNETES_READ_FAILED",
                    "Kubernetes: Failed to fetch "+LogSafe.text(spec)+": "
                    +(isSecretResource ? e.getClass().getSimpleName() : LogSafe.text(e.getMessage())));
            }
        }

    /**
     * a read that fails keeps what was read before, as before 0.9.1, when nothing was read again; reported, and read
     * again later (with a growing delay).
     */
    private void keepValuesReadBefore(K8sResourceSpec spec, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg,
                                      boolean isSecretResource, String problem, String message)
        {
        K8sResourceData previous;
        synchronized (lastRead)
            {
            K8sResourceData data = lastRead.get(spec.toString());
            previous = (data == null) ? null : data.copy();
            }
        EventRecorder.recordSourceUnavailable(context, location, problem,
                message+((previous != null) ? "; the values read before stay in use" : ""));
        if (previous != null)
            { processResourceData(previous, location, layeredCfg, isSecretResource); }
        readAgainLater(spec.toString());
        }

    /** keep a copy of what was read, wiping the one before; null forgets the resource. */
    private void remember(K8sResourceSpec spec, K8sResourceData data)
        {
        K8sResourceData old;
        synchronized (lastRead)
            { old = (data == null) ? lastRead.remove(spec.toString()) : lastRead.put(spec.toString(), data.copy()); }
        if (old != null)
            { old.wipe(); }
        }

    /** the resource is due for a read after a delay that doubles with each failure, 1 s to 60 s. */
    private void readAgainLater(String resource)
        {
        long delay = retryDelay.merge(resource, RETRY_DELAY_MIN_MS, (old, ignored)->Math.min(old*2, RETRY_DELAY_MAX_MS));
        readAgainAt.put(resource, System.currentTimeMillis()+delay);
        }


    /** format IDs of mConfigFormatRawFile; their layers have no keys of their own. */
    static final Set<String> RAW_FORMAT_IDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("text_file", "binary_file")));

    /**
     * the file format for a ConfigMap/Secret key by its extension, e.g. "app.yaml" -> the YAML format.
     * Formats list their extensions with the leading dot (".yaml").
     *
     * The raw formats (mConfigFormatRawFile: .txt, .cfg, .bin) are left out: their layer holds the whole content
     * under the empty key, so the key's name would be lost, and several such keys would collide.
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

    void processResourceData(K8sResourceData resourceData, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg, boolean isSecret)
        {
        // a ConfigMap's binaryData: one binary entry per key, never parsed (before 0.9.0 it was dropped, MLIB-160)
        Map<String, byte[]> binary = resourceData.getBinaryData();
        if (!isSecret && binary != null)
            {
            for (Map.Entry<String, byte[]> entry : binary.entrySet())
                {
                byte[] content = entry.getValue();
                if (content == null)
                    { continue; }
                if (content.length > maxValueSize)
                    {
                    EventRecorder.recordSourceUnavailable(context, location, "KUBERNETES_VALUE_TOO_LARGE",
                            "Kubernetes: skipping key "+LogSafe.text(entry.getKey())+": larger than "+KubernetesFeatures.MAX_VALUE_SIZE.name()+" ("+maxValueSize+" bytes)");
                    continue;
                    }
                layeredCfg.add(KubernetesConfigLayer.ofBytes(context, location, entry.getKey(), content), location);
                }
            }
        Map<String, byte[]> data = resourceData.getData();
        if (data == null || data.isEmpty()) return;

        // Collect formats
        Map<String, ConfigFormatInterface> formats = context.getConfigFormats();

        for (Map.Entry<String, byte[]> entry : data.entrySet())
            {
            String key = entry.getKey();
            byte[] content = entry.getValue();
            if ((content != null) && (content.length > maxValueSize))
                {
                // before 0.9.0 the main read path took any size; only the blob path checked
                EventRecorder.recordSourceUnavailable(context, location, "KUBERNETES_VALUE_TOO_LARGE",
                        "Kubernetes: skipping key "+LogSafe.text(key)+": larger than "+KubernetesFeatures.MAX_VALUE_SIZE.name()+" ("+maxValueSize+" bytes)");
                if (isSecret)
                    { java.util.Arrays.fill(content, (byte) 0); }
                continue;
                }

            // ConfigMaps only: a format layer would hold a Secret's values as plain entries, without SecretValue,
            // redaction or wiping. A Secret key stays one secret entry, whatever its extension.
            ConfigFormatInterface detectedFormat = isSecret ? null : findFormatForKey(key, formats.values());

            if (detectedFormat instanceof ConfigFileFormatInterface)
                {
                try (InputStream is = new ByteArrayInputStream(content))
                    {
                    layeredCfg.add(((ConfigFileFormatInterface) detectedFormat).readStream(is, location.child(detectedFormat, null)), location);
                    }
                catch (ConfigParseException e)
                    {
                    // a Secret's content never appears in the report, whatever the schema says
                    ParseProblemReporter.report(e, location, layeredCfg, isSecret);
                    }
                catch (IOException e)
                    {
                    logger.warn("Kubernetes: Failed to parse entry "+LogSafe.text(key)+" with format "+(detectedFormat != null ? detectedFormat.getFormatID() : "unknown")+": "+LogSafe.text(e.getMessage()));
                    }
                }
            else
                {
                // No format detected or simple key-value
                if (isSecret)
                    {
                    layeredCfg.add(new KubernetesSecretLayer(context, location, Collections.singletonMap(key, content)), location);
                    }
                else
                    {
                    layeredCfg.add(new KubernetesConfigLayer(context, location, Collections.singletonMap(key, new String(content, StandardCharsets.UTF_8))), location);
                    }
                }
            }
        }

    /**
     * watch a resource, from the given resource version on (so the current state is not reported as a change). When the
     * watch ends (the API server closes watches after a while, or a "410 Gone" says the version is too old), the
     * resource is due for a read, which starts a new watch; after an error, with a growing delay. Each event line is
     * read with a size limit, and only its type is looked at: the object, a Secret's data included, is never kept.
     */
    private void ensureWatch(String ns, String kind, String name, String resourceVersion)
        {
        HttpClient client = this.httpClient;
        if (client == null) return; // closed
        String watchKey = ns+"/"+kind+"/"+name;
        WatchHandle handle = new WatchHandle();
        if (watches.putIfAbsent(watchKey, handle) != null) return; // watched already

        // the same resource path as the read; before 0.9.0 "kind+s" gave /secretss for a "secrets/..." handle
        // and /ConfigMaps for mixed case, so such watches never worked (MLIB-160)
        String plural = "configmap".equalsIgnoreCase(kind) ? "configmaps" : "secrets";
        String path = API_V1_NAMESPACES+ns+"/"+plural+WATCH_PARAMS+name;
        if ((resourceVersion != null) && resourceVersion.matches("[0-9A-Za-z._-]{1,64}"))
            { path += "&resourceVersion="+resourceVersion; }

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(apiEndpoint+path))
                .GET();

        addAuthorization(reqBuilder);

        client.sendAsync(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream())
                .thenAccept(response->
                    {
                    if (response.statusCode() == 200)
                        {
                        if (handle.setStream(response.body()))
                            { new Thread(()->followWatch(watchKey, handle, response.body()), "k8s-watch-"+watchKey).start(); }
                        else
                            { watches.remove(watchKey, handle); } // closed while the request was under way
                        }
                    else
                        {
                        try { response.body().close(); } catch (IOException ignored) { }
                        if (!retryDelay.containsKey(watchKey)) // once, not at every retry
                            { logger.warn("Kubernetes: Watch failed for "+LogSafe.text(watchKey)+" (HTTP "+response.statusCode()+"); reading it again from time to time instead"); }
                        watches.remove(watchKey);
                        readAgainLater(watchKey);
                        }
                    })
                .exceptionally(ex->
                    {
                    logger.warn("Kubernetes: Watch error for "+LogSafe.text(watchKey)+": "+LogSafe.text(ex.getMessage()));
                    watches.remove(watchKey);
                    readAgainLater(watchKey);
                    return null;
                    });
        }

    private void followWatch(String watchKey, WatchHandle handle, InputStream body)
        {
        long started = System.currentTimeMillis();
        boolean failed = false;
        try (InputStream in = new java.io.BufferedInputStream(body))
            {
            byte[] line;
            while ((line = readWatchLine(in)) != null)
                {
                String type = watchEventType(line);
                Arrays.fill(line, (byte) 0); // a Secret's event carries its data
                if ("ERROR".equals(type)) // e.g. 410 Gone: the version is too old; read anew, then watch again
                    {
                    logger.debug("Kubernetes: Watch for "+LogSafe.text(watchKey)+" ended by the API server");
                    break;
                    }
                if (!"BOOKMARK".equals(type)) // ADDED, MODIFIED, DELETED; anything unknown counts as a change
                    {
                    logger.info("Kubernetes: Change detected for "+LogSafe.text(watchKey));
                    changedResources.add(watchKey);
                    }
                }
            }
        catch (ResponseTooLargeException e)
            {
            failed = true;
            logger.warn("Kubernetes: Watch event for "+LogSafe.text(watchKey)+" larger than "+MAX_RESPONSE_SIZE+" bytes; watch dropped");
            }
        catch (Exception e)
            {
            failed = true;
            logger.debug("Kubernetes: Watch stream closed for "+LogSafe.text(watchKey)+": "+e.getClass().getSimpleName());
            }
        finally
            {
            watches.remove(watchKey, handle);
            handle.close();
            }
        if (handle.isClosedByUs() || (httpClient == null))
            { return; } // storage closing
        // a watch that ends within seconds (a server ending each one at once) counts as failed: read again with a growing
        // delay, not at every check; one that ran for a while ended normally: read anew now, which watches again
        boolean shortLived = System.currentTimeMillis()-started < WATCH_MIN_LIFETIME_MS;
        if (failed || shortLived)
            { readAgainLater(watchKey); }
        else
            {
            retryDelay.remove(watchKey);
            readAgainAt.put(watchKey, System.currentTimeMillis());
            }
        }

    private static final long WATCH_MIN_LIFETIME_MS = 5000;

    /**
     * one line of a watch stream, at most {@link #MAX_RESPONSE_SIZE} bytes; buffers left behind are wiped.
     *
     * @return the line without its line end; null at the end of the stream
     * @throws ResponseTooLargeException if the line is longer
     */
    static byte[] readWatchLine(InputStream in) throws IOException
        {
        byte[] buffer = new byte[8192];
        int length = 0;
        int c;
        while ((c = in.read()) != -1)
            {
            if (c == '\n')
                { break; }
            if (length == buffer.length)
                {
                if (length >= MAX_RESPONSE_SIZE)
                    {
                    Arrays.fill(buffer, (byte) 0);
                    throw new ResponseTooLargeException();
                    }
                byte[] larger = Arrays.copyOf(buffer, Math.min(length*2, MAX_RESPONSE_SIZE+1));
                Arrays.fill(buffer, (byte) 0);
                buffer = larger;
                }
            buffer[length++] = (byte) c;
            }
        if ((c == -1) && (length == 0))
            { return null; }
        byte[] line = Arrays.copyOf(buffer, length);
        Arrays.fill(buffer, (byte) 0);
        return line;
        }

    private static final java.util.regex.Pattern WATCH_EVENT_TYPE = java.util.regex.Pattern.compile("^\\s*\\{\\s*\"type\"\\s*:\\s*\"([A-Za-z]+)\"");

    /**
     * the type of a watch event: the API server writes it first ({@code {"type":"MODIFIED","object":...}}), so only the
     * line's start is looked at. Before 0.9.1 the whole line was searched, so "ADDED" in a value counted as well.
     *
     * @return ADDED, MODIFIED, DELETED, BOOKMARK, ERROR; null if the line does not start that way
     */
    static String watchEventType(byte[] line)
        {
        String start = new String(line, 0, Math.min(line.length, 64), StandardCharsets.ISO_8859_1);
        java.util.regex.Matcher m = WATCH_EVENT_TYPE.matcher(start);
        return m.find() ? m.group(1) : null;
        }

    /**
     * @param json   the API response for a ConfigMap or Secret
     * @param secret true for a Secret: its {@code data} is Base64, as {@code binaryData} always is.
     *               A ConfigMap's {@code data} is plain text (until 0.8.17 it was Base64-decoded as well, so
     *               ordinary values were dropped as "not base64" or decoded into garbage).
     * @return the data of the response
     * @throws IllegalArgumentException if the response is not readable JSON (also: nested too deeply); the message
     *                                  names the parser's exception type only, never content
     */
    K8sResourceData parseK8sResponse(String json, final boolean secret)
        {
        final Map<String, byte[]> data = new HashMap<>();
        final Map<String, byte[]> binaryData = new HashMap<>();
        final String[] resourceVersion = new String[1];

        try
            {
            JsonStreamParser.parseJson(json, new JsonStreamParser.JsonStreamConsumer()
            {
                private String  currentKey;
                private boolean inData       = false;
                private boolean inBinaryData = false;
                private boolean inMetadata   = false;

                @Override
                public void consumeObjectEntryStart(int line, int column, int level, String key)
                    {
                    if (level == 1)
                        {
                        inData = "data".equals(key);
                        inBinaryData = "binaryData".equals(key);
                        inMetadata = "metadata".equals(key);
                        }
                    if (level == 2 && (inData || inBinaryData || inMetadata))
                        {
                        currentKey = key;
                        }
                    }

                @Override
                public void consumeString(int line, int column, int level, String string)
                    {
                    if (level == 2 && inMetadata && "resourceVersion".equals(currentKey))
                        { resourceVersion[0] = string; } // where a watch starts, so it does not report the current state as a change
                    else if (level == 2 && (inData || inBinaryData) && currentKey != null)
                        {
                        try
                            {
                            // binaryData is Base64, and so is a Secret's data; a ConfigMap's data is plain UTF-8 text
                            byte[] decoded = (inBinaryData || secret)
                                    ? Base64.getDecoder().decode(string.trim())
                                    : string.getBytes(StandardCharsets.UTF_8);
                            if (inBinaryData)
                                {
                                binaryData.put(currentKey, decoded);
                                }
                            else
                                {
                                data.put(currentKey, decoded);
                                }
                            }
                        catch (IllegalArgumentException e)
                            {
                            logger.warn("Kubernetes: Failed to decode "+(inBinaryData ? "binaryData" : "data")+" for key "+LogSafe.text(currentKey)+" (not base64)");
                            }
                        }
                    }

                @Override
                public void consumeObjectEntryEnd(int line, int column, int level)
                    {
                    currentKey = null;
                    }

                @Override
                public void consumeNull(int line, int column, int level) { }

                @Override
                public void consumeFalse(int line, int column, int level) { }

                @Override
                public void consumeTrue(int line, int column, int level) { }

                @Override
                public void consumeNumberInteger(int line, int column, int level, int i) { }

                @Override
                public void consumeNumberLong(int line, int column, int level, long l) { }

                @Override
                public void consumeNumberDouble(int line, int column, int level, double v) { }

                @Override
                public void consumeNumberBigInteger(int line, int column, int level, BigInteger bigInteger) { }

                @Override
                public void consumeNumberBigDecimal(int line, int column, int level, BigDecimal bigDecimal) { }

                @Override
                public void consumeObjectStart(int line, int column, int level) { }

                @Override
                public void consumeObjectEnd(int line, int column, int level)
                    {
                    if (level == 1)
                        {
                        inData = false;
                        inBinaryData = false;
                        inMetadata = false;
                        }
                    }

                @Override
                public void consumeArrayStart(int line, int column, int level) { }

                @Override
                public void consumeArrayEnd(int line, int column, int level) { }
            });
            }
        catch (Exception e)
            {
            // never a layer with only the keys parsed before the error (until 0.9.1 it was, with a WARNING);
            // the caller treats it as a failed read: the values read before stay, reported
            new K8sResourceData(data, binaryData).wipe();
            throw new IllegalArgumentException("response is not readable JSON ("+e.getClass().getSimpleName()+")");
            }
        return new K8sResourceData(data, binaryData, resourceVersion[0]);
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, org.metabit.platform.support.config.schema.ConfigSchema configSchema, LayeredConfigurationInterface layeredConfiguration)
        {
        // Kubernetes sources are read-only in this implementation.
        return null;
        }

    @Override
    public void updateBlobConfigurations(String sanitizedConfigName, ConfigStorageLocation location, BlobSink blobConfig)
        {
        if (httpClient == null || location.getStorage() != this)
            {
            return;
            }

        K8sResourceSpec spec = K8sResourceSpec.parse(location.getHandle().toString(), this.namespace);
        if (spec == null) return;

        String path;
        if ("configmap".equalsIgnoreCase(spec.kind))
            {
            path = API_V1_NAMESPACES+spec.namespace+CONFIGMAPS+spec.name;
            }
        else if ("secret".equalsIgnoreCase(spec.kind))
            {
            path = API_V1_NAMESPACES+spec.namespace+SECRETS+spec.name;
            }
        else return;

        try
            {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(apiEndpoint+path))
                    .GET();

            addAuthorization(reqBuilder);

            HttpResponse<InputStream> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            String body = readBoundedBody(response);

            if (response.statusCode() == 200)
                {
                K8sResourceData resourceData = parseK8sResponse(body, "secret".equalsIgnoreCase(spec.kind));
                for (Map.Entry<String, byte[]> entry : resourceData.getData().entrySet())
                    {
                    byte[] bytes = entry.getValue();
                    if (bytes.length > maxValueSize)
                        {
                        logger.warn("Kubernetes: Skipping key "+LogSafe.text(entry.getKey())+" in "+LogSafe.text(spec)+" because it exceeds "+KubernetesFeatures.MAX_VALUE_SIZE.name()+" ("+maxValueSize+")");
                        continue;
                        }
                    blobConfig.addBytes(location, bytes);
                    }
                for (Map.Entry<String, byte[]> entry : resourceData.getBinaryData().entrySet())
                    {
                    if (entry.getValue().length > maxValueSize)
                        {
                        logger.warn("Kubernetes: Skipping binary key "+LogSafe.text(entry.getKey())+" in "+LogSafe.text(spec)+" because it exceeds "+KubernetesFeatures.MAX_VALUE_SIZE.name()+" ("+maxValueSize+")");
                        continue;
                        }
                    blobConfig.addBytes(location, entry.getValue());
                    }
                }
            }
        catch (Exception e)
            {
            logger.warn("Kubernetes: Failed to fetch binary data for "+LogSafe.text(spec)+": "+LogSafe.text(e.getMessage()));
            }
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        // Not implemented for Kubernetes API sources yet.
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
            return true; // the watch ended, or a read failed: read anew (which watches again)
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
        if (handle == null)
            { return null; }
        K8sResourceSpec spec = K8sResourceSpec.parse(handle.toString(), this.namespace);
        return (spec == null) ? null : spec.toString();
        }

    @Override
    public void close()
        {
        stopTokenWatcher();
        httpClient = null; // first: an ending watch then starts no new one
        for (WatchHandle handle : watches.values())
            {
            handle.shutdown();
            }
        watches.clear();
        synchronized (lastRead)
            {
            lastRead.values().forEach(K8sResourceData::wipe);
            lastRead.clear();
            }
        byte[] oldToken = this.token;
        this.token = null;
        if (oldToken != null)
            {
            Arrays.fill(oldToken, (byte) 0);
            }
        }

    /**
     * Starts a token watcher for changes in the service account token file.
     * NB:
     * The token file will not be updated by writing.
     * Instead, it will be updated by Kubernetes by rotating the symlink.
     * Using exponential backoff to ensure we read the token once it is ready.
     */
    private void startTokenWatcher()
        {
        if (saTokenPath == null) return;
        File tokenFile = new File(saTokenPath);
        File parentDir = tokenFile.getParentFile();
        if (parentDir == null || !parentDir.exists()) return;

        try
            {
            this.tokenWatchService = java.nio.file.FileSystems.getDefault().newWatchService();
            parentDir.toPath().register(tokenWatchService,
                    java.nio.file.StandardWatchEventKinds.ENTRY_CREATE,
                    java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY,
                    java.nio.file.StandardWatchEventKinds.ENTRY_DELETE);
            tokenWatchThread = new Thread(()->
                {
                try
                    {
                    while (!Thread.currentThread().isInterrupted())
                        {
                        java.nio.file.WatchKey key = tokenWatchService.take();
                        boolean tokenChanged = false;
                        for (java.nio.file.WatchEvent<?> event : key.pollEvents())
                            {
                            java.nio.file.Path changedPath = (java.nio.file.Path) event.context();
                            String filename = changedPath.toString();
                            // Kubernetes rotates tokens by updating symlinks, often involving "..data"
                            if (filename.equals(tokenFile.getName()) || filename.equals("..data"))
                                {
                                tokenChanged = true;
                                }
                            }
                        if (tokenChanged)
                            {
                            // brief pause to allow Kubernetes symlink rotation to complete before re-reading the token
                            // we use an exponential backoff to ensure we read the token once it is ready
                            long[] backoffs = {0, 50, 100, 200, 1000, 5000};
                            boolean success = false;
                            for (long backoff : backoffs)
                                {
                                if (backoff > 0)
                                    {
                                    Thread.sleep(backoff);
                                    }
                                if (reloadTokenInternal())
                                    {
                                    success = true;
                                    break;
                                    }
                                }
                            if (!success)
                                {
                                logger.warn("Kubernetes: Failed to reload token after multiple attempts");
                                }
                            }
                        if (!key.reset()) break;
                        }
                    }
                catch (InterruptedException e)
                    {
                    Thread.currentThread().interrupt();
                    }
                catch (Exception e)
                    {
                    logger.warn("Kubernetes: Token watcher thread error: "+LogSafe.text(e.getMessage()));
                    }
                }, "k8s-token-watcher");
            tokenWatchThread.setDaemon(true);
            tokenWatchThread.start();
            logger.info("Kubernetes: Started token watcher for "+LogSafe.text(saTokenPath));
            }
        catch (IOException e)
            {
            logger.warn("Kubernetes: Failed to start token watcher: "+LogSafe.text(e.getMessage()));
            }
        }

    private synchronized void reloadToken()
        {
        reloadTokenInternal();
        }

    private synchronized boolean reloadTokenInternal()
        {
        try
            {
            File tokenFile = new File(saTokenPath);
            if (tokenFile.exists())
                {
                byte[] newToken = readTokenFile(tokenFile);
                if (newToken == null || newToken.length == 0)
                    {
                    return false;
                    }
                if (!Arrays.equals(newToken, this.token))
                    {
                    if (this.token != null)
                        {
                        Arrays.fill(this.token, (byte) 0);
                        }
                    this.token = newToken;
                    logger.info("Kubernetes: ServiceAccount token reloaded");
                    }
                else
                    {
                    Arrays.fill(newToken, (byte) 0);
                    }
                return true;
                }
            }
        catch (Exception e)
            {
            logger.warn("Kubernetes: Failed to reload token: "+LogSafe.text(e.getMessage()));
            }
        return false;
        }

    private byte[] readTokenFile(File file)
        {
        try (InputStream is = Files.newInputStream(file.toPath()))
            {
            byte[] raw = is.readAllBytes();
            // trim whitespace
            int start = 0;
            while (start < raw.length && Character.isWhitespace(raw[start])) start++;
            int end = raw.length;
            while (end > start && Character.isWhitespace(raw[end-1])) end--;

            if (start > 0 || end < raw.length)
                {
                byte[] trimmed = Arrays.copyOfRange(raw, start, end);
                Arrays.fill(raw, (byte) 0);
                return trimmed;
                }
            return raw;
            }
        catch (IOException e)
            {
            logger.warn("Kubernetes: Failed to read token file "+LogSafe.text(file)+": "+LogSafe.text(e.getMessage()));
            return null;
            }
        }

    private void stopTokenWatcher()
        {
        if (tokenWatchThread != null)
            {
            tokenWatchThread.interrupt();
            tokenWatchThread = null;
            }
        if (tokenWatchService != null)
            {
            try
                {
                tokenWatchService.close();
                }
            catch (IOException e)
                {
                // ignore
                }
            tokenWatchService = null;
            }
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        Object handle = configLocation.getHandle();
        return URI.create("kubernetes://"+(handle != null ? handle.toString() : "unknown")+(key != null ? "/"+key : ""));
        }

    @Override
    public boolean isPreferredTestLocation(ConfigStorageLocation location)
        {
        return false;
        }

    private static class WatchHandle
    {
        private InputStream stream;
        private boolean     closedByUs; // closed by close(), not ended by the server

        /** @return false if the storage closed meanwhile; the stream is then closed at once */
        public synchronized boolean setStream(InputStream stream)
            {
            this.stream = stream;
            if (closedByUs)
                { close(); }
            return !closedByUs;
            }

        /** the storage closes: end the watch for good. */
        public synchronized void shutdown()
            {
            closedByUs = true;
            close();
            }

        public synchronized boolean isClosedByUs() { return closedByUs; }

        public synchronized void close()
            {
            if (stream != null)
                {
                try { stream.close(); } catch (Exception ignored) { }
                stream = null;
                }
            }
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

        /**
         * parses "[namespace/]kind/name". Namespace and name go into the API request path, so both must follow
         * the Kubernetes naming rules; anything else yields null.
         */
        static K8sResourceSpec parse(String resourceSpec, String defaultNamespace)
            {
            String[] parts = resourceSpec.split("/");
            K8sResourceSpec spec;
            if (parts.length == 3)
                {
                spec = new K8sResourceSpec(parts[0], parts[1], parts[2]);
                }
            else if (parts.length == 2)
                {
                spec = new K8sResourceSpec(defaultNamespace, parts[0], parts[1]);
                }
            else
                {
                return null;
                }
            if (!isValidNamespace(spec.namespace) || !isValidResourceName(spec.name))
                {
                return null;
                }
            return spec;
            }

        @Override
        public String toString()
            {
            return namespace+"/"+kind+"/"+name;
            }
    }

    static class K8sResourceData
    {
        private final Map<String, byte[]> data;
        private final Map<String, byte[]> binaryData;
        private final String              resourceVersion; // metadata.resourceVersion; null if not known

        public K8sResourceData(Map<String, byte[]> data, Map<String, byte[]> binaryData)
            {
            this(data, binaryData, null);
            }

        K8sResourceData(Map<String, byte[]> data, Map<String, byte[]> binaryData, String resourceVersion)
            {
            this.data = data;
            this.binaryData = binaryData;
            this.resourceVersion = resourceVersion;
            }

        public Map<String, byte[]> getData() { return data; }

        public Map<String, byte[]> getBinaryData() { return binaryData; }

        String getResourceVersion() { return resourceVersion; }

        /** @return a copy with arrays of its own: a configuration wipes its layers when closed */
        K8sResourceData copy()
            { return new K8sResourceData(deepCopy(data), deepCopy(binaryData), resourceVersion); }

        void wipe()
            {
            for (Map<String, byte[]> map : Arrays.asList(data, binaryData))
                {
                if (map != null)
                    { map.values().forEach(b->{ if (b != null) Arrays.fill(b, (byte) 0); }); }
                }
            }

        private static Map<String, byte[]> deepCopy(Map<String, byte[]> map)
            {
            if (map == null)
                { return null; }
            Map<String, byte[]> copy = new HashMap<>();
            map.forEach((k, v)->copy.put(k, (v == null) ? null : v.clone()));
            return copy;
            }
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

    static class KubernetesSecretLayer implements ConfigLayerInterface
    {
        private final ConfigFactoryContext                context;
        private final ConfigStorageLocation               location;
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

            SecretValue secretValue = new BasicSecretValue(value, SecretType.PLAIN_TEXT);

            return new SecretConfigEntryLeaf(hierarchicalKey, secretValue, ConfigEntryMetadata.ofLayer(this));
            }

        @Override
        public void erase()
            {
            context.getLogger().info("Kubernetes: Erasing secret layer for "+location);
            for (byte[] buffer : data.values())
                {
                if (buffer != null)
                    {
                    java.util.Arrays.fill(buffer, (byte) 0);
                    }
                }
            data.clear();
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
}
//___EOF___