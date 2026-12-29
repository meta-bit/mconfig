/*
 * Copyright 2018-2026 metabit GmbH
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.metabit.platform.support.config.source.vault;

import com.bettercloud.vault.EnvironmentLoader;
import com.bettercloud.vault.Vault;
import com.bettercloud.vault.VaultConfig;
import com.bettercloud.vault.VaultException;
import com.bettercloud.vault.response.AuthResponse;
import com.bettercloud.vault.response.LogicalResponse;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.spi.TransportSecurity;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * one HashiCorp Vault server, as a storage instance. The default instance is configured by the bootstrap
 * configuration ({@code vault.properties}); one created for a {@link VaultSource} takes its parameters from there,
 * key by key, and the rest from the bootstrap configuration.
 */
public final class VaultConfigStorage implements ConfigStorageInstance
{
    /** the storage ID */
    public static final String STORAGE_ID = "vault";
    // instance parameters: the bootstrap-configuration keys a VaultSource may set
    static final String     P_ADDRESS    = "address";
    static final String     P_TOKEN      = "token";
    static final String     P_ENGINE     = "engine";
    static final String     P_KV_VERSION = "kvVersion";
    public static final int HTTP_OK        = 200;
    static final int        HTTP_FORBIDDEN = 403;
    static final int        HTTP_NOT_FOUND = 404;
    static final String DEFAULT_KUBERNETES_MOUNT         = "kubernetes";
    // login and the swap of client and config are guarded by authLock; reads use the current client without locking.
    // Change checks run on another thread than the application's reads, so both may hit an expired token at once.
    private final    Object                 authLock = new Object();
    private volatile VaultConfig            vaultConfig;
    private volatile Vault                  vault;
    private EnvironmentLoader      environmentLoader;
    private boolean                allowInsecureTransport = false;
    private ConfigLoggingInterface         logger;
    private ConfigFactoryContext           ctx;
    private String                 enginePath;
    private int                    kvVersion;
    // per secret path: when it was last reported as due for a re-read (since 0.9.1; one value for all before, so with
    // several paths on one instance only the first one asked was ever read again)
    private final Map<Object, Long> lastCheck = new java.util.concurrent.ConcurrentHashMap<>();
    // per secret path: a copy of what was read last, for a re-read that fails (guarded by itself)
    private final Map<String, Map<String, byte[]>> lastRead = new HashMap<>();
    private long                   pollInterval;
    private volatile boolean       initialized  = false;
    private final String              instanceID;
    private final Map<String, Object> parameters; // from the spec; the factory erases its credentials at close
    // a token read from the bootstrap configuration; this instance's own copy, erased at close()
    private SecretValue            bootstrapToken;
    // Kubernetes login settings, kept for the re-login; resolved once in postInit()
    private Path                   kubernetesTokenPath;
    private String                 kubernetesRole;
    private String                 kubernetesMount;
    private boolean                kubernetesAuth = false;

    /** the default instance: everything from the bootstrap configuration. */
    VaultConfigStorage()
        {
        this(STORAGE_ID, Collections.emptyMap());
        }

    /**
     * @param instanceID an ID for diagnostics
     * @param parameters instance parameters (checked by {@link VaultStorageProvider}); they win over the bootstrap
     *                   configuration key by key
     */
    VaultConfigStorage(String instanceID, Map<String, Object> parameters)
        {
        this.instanceID = instanceID;
        this.parameters = parameters;
        }

    @Override
    public String getProviderID()
        {
        return STORAGE_ID;
        }

    @Override
    public String getInstanceID()
        {
        return instanceID;
        }

    /**
     * the provider's test(): not in test mode, unless {@code VAULT_BYPASS_TEST} is set.
     *
     * @param settings the factory's settings
     * @param logger   unused
     * @return true if Vault may be used
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return !Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)) || Boolean.TRUE.equals(settings.getBoolean(VaultFeatures.BYPASS_TEST));
        }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.logger = ctx.getLogger();
        this.ctx = ctx;
        return true;
        }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        // Self-configuration from lower-precedence parts of mConfig.
        // Scope is restricted to local sources to prevent circular reads against this (not yet initialized) storage.
        String bootstrapName = ctx.getSettings().getString(VaultFeatures.BOOTSTRAP_CONFIG_NAME);
        Configuration cfg = bootstrapCtx.getRestrictedConfig(bootstrapName, EnumSet.of(ConfigScope.PRODUCT, ConfigScope.HOST, ConfigScope.USER, ConfigScope.APPLICATION));
        String address = null;
        try
            {
            // The module stays inactive unless a Vault address was configured explicitly.
            // There is no default address: credentials must only go to an endpoint the operator chose.
            address = (parameters.get(P_ADDRESS) != null) ? (String) parameters.get(P_ADDRESS) : optString(cfg, P_ADDRESS);
            if (address == null || address.trim().isEmpty())
                {
                if (logger != null)
                    {
                    logger.info("Vault storage inactive: no address configured (key 'address' in the '"+LogSafe.text(bootstrapName)+"' configuration).");
                    }
                return;
                }
            this.allowInsecureTransport = Boolean.TRUE.equals(optBoolean(cfg, "auth/allowInsecureTransport"));
            this.environmentLoader = new AllowlistEnvironmentLoader(allowInsecureTransport);

            this.enginePath = (parameters.get(P_ENGINE) != null) ? (String) parameters.get(P_ENGINE) : cfg.getString(P_ENGINE);
            this.kvVersion = (parameters.get(P_KV_VERSION) != null) ? ((Number) parameters.get(P_KV_VERSION)).intValue() : cfg.getInteger(P_KV_VERSION);
            this.pollInterval = cfg.getLong("pollIntervalMs");

            String tokenPath = resolveTokenPath(cfg);
            this.kubernetesTokenPath = (tokenPath != null) ? Paths.get(tokenPath) : null; // null: no Kubernetes login
            this.kubernetesRole = optString(cfg, "auth/kubernetes/role");
            if (kubernetesRole == null || kubernetesRole.trim().isEmpty())
                {
                kubernetesRole = ctx.getSettings().getString(ConfigFeature.APPLICATION_NAME);
                }
            this.kubernetesMount = optString(cfg, "auth/kubernetes/mount");
            if (kubernetesMount == null || kubernetesMount.trim().isEmpty())
                {
                kubernetesMount = DEFAULT_KUBERNETES_MOUNT;
                }

            synchronized (authLock)
                {
                setClient(newVaultConfig(address.trim(), null));
                authenticate(cfg);
                }
            this.initialized = true;
            }
        catch (Exception e)
            {
            EventRecorder.recordSourceUnavailable(ctx, null, "VAULT_INIT_FAILED",
                    "Vault storage failed to initialize ("+LogSafe.text(address)+"): "
                    +((e instanceof ConfigException) ? LogSafe.text(e.getMessage()) : describeReadFailure(e))); // mConfig's own message names the setting; the driver's may quote a response
            }
        }

    /**
     * an explicitly configured token ({@link VaultSource#token}, or {@code token} in the bootstrap configuration)
     * is used as given; the Kubernetes login is only the automatic choice when no token is configured.
     */
    private void authenticate(Configuration cfg) throws VaultException
        {
        // 1. Explicit token. Held as a SecretValue; the driver takes a String, made only at the call (newVaultConfig).
        SecretValue token = (SecretValue) parameters.get(P_TOKEN);
        if (token == null)
            {
            this.bootstrapToken = optSecret(cfg, P_TOKEN);
            token = bootstrapToken;
            }
        if (token != null)
            {
            if (!TransportSecurity.isSecure(vaultConfig.getAddress()) && logger != null)
                {
                logger.warn("Vault: the configured token is sent over an unencrypted connection to "+LogSafe.text(vaultConfig.getAddress()));
                }
            try
                {
                setClient(newVaultConfigWithToken(vaultConfig.getAddress(), token));
                }
            finally
                {
                // a static token is used once (no re-login with it); the own copy goes right away
                if (bootstrapToken != null)
                    {
                    bootstrapToken.erase();
                    bootstrapToken = null;
                    }
                }
            return;
            }

        // 2. Kubernetes Auth (auto-detected by the ServiceAccount token file)
        // Without either, the driver falls back to the VAULT_TOKEN environment variable (see AllowlistEnvironmentLoader).
        if ((kubernetesTokenPath != null) && Files.isRegularFile(kubernetesTokenPath))
            {
            if (!TransportSecurity.isSecure(vaultConfig.getAddress()) && !allowInsecureTransport)
                {
                if (logger != null)
                    {
                    logger.info("Vault: Kubernetes login skipped, the address is not https ("+LogSafe.text(vaultConfig.getAddress())+"). "
                            +"Expected when using a local Vault Agent; otherwise set auth/allowInsecureTransport=true (development only).");
                    }
                }
            else
                {
                this.kubernetesAuth = true; // even if this first login fails, a later read retries it
                loginByKubernetes();
                }
            }
        }

    /**
     * logs in with the pod's ServiceAccount token. Caller holds {@code authLock}.
     * The token file is read fresh at every login: projected tokens are rotated by the kubelet.
     *
     * @return true if the login succeeded
     */
    private boolean loginByKubernetes()
        {
        byte[] tokenBytes = null;
        try
            {
            tokenBytes = Files.readAllBytes(kubernetesTokenPath);
            String jwt = new String(tokenBytes, StandardCharsets.UTF_8).trim();
            // log in without the previous client token; it may be the one that expired
            Vault loginClient = new Vault(newVaultConfig(vaultConfig.getAddress(), null));
            AuthResponse response = loginClient.auth().loginByJwt(kubernetesMount, kubernetesRole, jwt);
            setClient(newVaultConfig(vaultConfig.getAddress(), response.getAuthClientToken()));
            if (logger != null)
                {
                logger.info("Authenticated to Vault via Kubernetes (mount: "+LogSafe.text(kubernetesMount)+", role: "+LogSafe.text(kubernetesRole)+")");
                }
            return true;
            }
        catch (Exception e)
            {
            if (logger != null)
                {
                logger.warn("Vault: Kubernetes login failed (mount: "+LogSafe.text(kubernetesMount)+", role: "+LogSafe.text(kubernetesRole)+"): "+describeReadFailure(e));
                }
            return false;
            }
        finally
            {
            if (tokenBytes != null)
                {
                java.util.Arrays.fill(tokenBytes, (byte) 0);
                }
            }
        }

    /**
     * whether the client's token is still accepted ({@code auth/token/lookup-self}, allowed by Vault's default policy).
     * A refused read with a valid token is a policy decision, and a new login would only create another token.
     * If the lookup itself fails (expired token, or no answer), the caller tries a fresh login.
     */
    private boolean isTokenValid(Vault client)
        {
        try
            {
            client.auth().lookupSelf();
            return true;
            }
        catch (Exception e)
            {
            return false;
            }
        }

    /**
     * one fresh Kubernetes login after a read was refused with the given client.
     * If another thread has replaced the client meanwhile, its login is used instead of a second one.
     *
     * @param refusedClient the client whose read was refused
     * @return true if a client from a newer login is available
     */
    private boolean reLogin(Vault refusedClient)
        {
        synchronized (authLock)
            {
            if (vault != refusedClient)
                {
                return true;
                }
            return loginByKubernetes();
            }
        }

    /* caller holds authLock (or is in postInit, before any read) */
    private void setClient(VaultConfig config)
        {
        Vault client = new Vault(config);
        this.vaultConfig = config;
        this.vault = client;
        }

    /**
     * token path: {@code auth/kubernetes/tokenPath}; its default, the standard ServiceAccount token path, comes from the
     * module's schema; without it there is no Kubernetes login. Like Vault Agent and Spring Cloud Vault, the Vault login has its own setting and does not take
     * the Kubernetes modules' token path: the recommended token for Vault is a projected one with a Vault audience.
     */
    private String resolveTokenPath(Configuration cfg)
        {
        String path = optString(cfg, "auth/kubernetes/tokenPath");
        if (path == null || path.trim().isEmpty())
            {
            // only without the module's schema (SCHEMA_ERROR), or with an application schema lacking the key: a static
            // token still works, only the Kubernetes login is not possible
            if (logger != null)
                { logger.warn("Vault: auth/kubernetes/tokenPath is not set (is the module's schema missing or replaced?); no Kubernetes login."); }
            return null;
            }
        return path.trim();
        }

    private VaultConfig newVaultConfig(String address, String token) throws VaultException
        {
        VaultConfig config = new VaultConfig().environmentLoader(environmentLoader).address(address);
        // the driver inserts "data/" after the mount for KV v2 reads, and unwraps the v2 response
        config.engineVersion(kvVersion >= 2 ? 2 : 1);
        if (enginePath != null && !enginePath.isEmpty())
            {
            config.prefixPath(enginePath);
            }
        if (token != null)
            {
            config.token(token);
            }
        return config.build();
        }

    /* the driver takes the token as a String only; it is made here, at the call, and nowhere else */
    private VaultConfig newVaultConfigWithToken(String address, SecretValue token) throws VaultException
        {
        char[] chars = token.getChars();
        try
            {
            return newVaultConfig(address, new String(chars));
            }
        finally
            {
            Arrays.fill(chars, '\0');
            }
        }

    private static String optString(Configuration cfg, String key)
        {
        try
            {
            return cfg.getString(key);
            }
        catch (ConfigException e) // missing entry, with EXCEPTION_ON_MISSING_ENTRY
            {
            return null;
            }
        }

    /**
     * a secret from the bootstrap configuration, as this instance's own copy (the caller erases it).
     * The module's schema marks {@code token} SECRET; should that schema not apply, the plain entry is taken.
     */
    private static SecretValue optSecret(Configuration cfg, String key)
        {
        try
            {
            SecretValue found = cfg.getSecret(key);
            if (found != null)
                {
                return new BasicSecretValue(found.getValue(), found.getType()); // a copy: the original may belong to a layer
                }
            String plain = cfg.getString(key);
            if (plain == null)
                {
                return null;
                }
            byte[] bytes = plain.getBytes(StandardCharsets.UTF_8);
            try
                {
                return new BasicSecretValue(bytes, SecretType.PLAIN_TEXT);
                }
            finally
                {
                Arrays.fill(bytes, (byte) 0); // the constructor copied it
                }
            }
        catch (ConfigException e) // missing entry, with EXCEPTION_ON_MISSING_ENTRY
            {
            return null;
            }
        }

    private static Boolean optBoolean(Configuration cfg, String key)
        {
        try
            {
            return cfg.getBoolean(key);
            }
        catch (ConfigException e) // missing entry, with EXCEPTION_ON_MISSING_ENTRY
            {
            return null;
            }
        }

    /**
     * controls which environment variables the Vault driver may read on its own.
     * <p>
     * The driver consults the environment in {@code VaultConfig.build()} and {@code SslConfig.build()}.
     * Allowed: {@code VAULT_TOKEN} (environment only; the driver's fallback to the file {@code ~/.vault-token} is not used),
     * {@code VAULT_SSL_CERT}, {@code VAULT_OPEN_TIMEOUT}, {@code VAULT_READ_TIMEOUT}.
     * {@code VAULT_SSL_VERIFY} only with {@code auth/allowInsecureTransport}, since {@code false} disables TLS verification.
     * {@code VAULT_ADDR} is not taken from here: the address is configured through mConfig.
     */
    static final class AllowlistEnvironmentLoader extends EnvironmentLoader
    {
        private final boolean allowInsecureTransport;

        AllowlistEnvironmentLoader(boolean allowInsecureTransport)
            {
            this.allowInsecureTransport = allowInsecureTransport;
            }

        @Override
        public String loadVariable(String name)
            {
            if (!isAllowed(name, allowInsecureTransport))
                {
                return null;
                }
            return System.getenv(name);
            }

        static boolean isAllowed(String name, boolean allowInsecureTransport)
            {
            switch (name)
                {
                case "VAULT_TOKEN":
                case "VAULT_SSL_CERT":
                case "VAULT_OPEN_TIMEOUT":
                case "VAULT_READ_TIMEOUT":
                    return true;
                case "VAULT_SSL_VERIFY":
                    return allowInsecureTransport;
                default:
                    return false;
                }
            }
    }

    @Override
    public void updateConfigurationLayers(String name, ConfigStorageLocation location, LayeredConfigurationInterface layered)
        {
        if (!initialized || (location.getStorage() != this))
            {
            return;
            }
        Object handle = location.getHandle();
        if (!(handle instanceof String))
            {
            EventRecorder.recordSourceUnavailable(ctx, location, "VAULT_READ_FAILED",
                    "Vault location without a secret path: '"+LogSafe.text(location.toLocationString())+"'");
            return;
            }
        // KV v2: the driver inserts "data/" after the mount path (see newVaultConfig)
        String fullPath = enginePath+"/"+handle;
        boolean deniedByPolicy = false;
        try
            {
            Vault client = this.vault;
            if (client == null) // closed meanwhile
                {
                return;
                }
            LogicalResponse response = client.logical().read(fullPath);
            int status = response.getRestResponse().getStatus();
            if (status == HTTP_FORBIDDEN && kubernetesAuth)
                {
                if (isTokenValid(client))
                    {
                    // the token works; the policy does not allow this path. A login would not change that.
                    deniedByPolicy = true;
                    }
                else if (reLogin(client))
                    {
                    // token expired or revoked: one fresh login, one retry
                    Vault renewed = this.vault;
                    if (renewed == null) // closed meanwhile
                        {
                        return;
                        }
                    response = renewed.logical().read(fullPath);
                    status = response.getRestResponse().getStatus();
                    }
                }

            if (status == HTTP_OK)
                {
                Map<String, String> data = response.getData();
                Map<String, byte[]> byteData = new HashMap<>();
                for (Map.Entry<String, String> entry : data.entrySet())
                    {
                    if (entry.getValue() != null)
                        {
                        byteData.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
                        }
                    }
                remember((String) handle, byteData);
                layered.add(new VaultConfigLayer(location, byteData), location);
                return;
                }
            if ((status == HTTP_NOT_FOUND) || (status == HTTP_FORBIDDEN))
                { remember((String) handle, null); } // deleted, or access refused: an answer, not an outage; the values go
            if (status == HTTP_NOT_FOUND)
                {
                if (logger != null)
                    {
                    logger.debug("Vault: nothing stored at '"+LogSafe.text(location.toLocationString())+"'");
                    }
                }
            else if (status == HTTP_FORBIDDEN)
                {
                String reason = deniedByPolicy ? "; the token is valid, so the policy does not allow this path"
                        : kubernetesAuth ? ", also after a fresh Kubernetes login"
                        : ". The token may have expired; a static token cannot be renewed by mConfig";
                EventRecorder.recordSourceUnavailable(ctx, location, "VAULT_ACCESS_DENIED",
                        "Vault refused access to '"+LogSafe.text(fullPath)+"' (HTTP 403)"+reason);
                }
            else
                {
                keepValuesReadBefore(location, layered, "Vault read of '"+LogSafe.text(fullPath)+"' failed (HTTP "+status+")");
                }
            }
        catch (Exception e)
            {
            // Vault is a secret store: a failure while handling a response may quote its content.
            // Report error type and HTTP status only, as for Kubernetes Secrets.
            keepValuesReadBefore(location, layered, "Vault read of '"+LogSafe.text(fullPath)+"' failed: "+describeReadFailure(e));
            }
        }

    /**
     * a re-read that fails keeps what was read before, as before 0.9.1, when nothing was read again; reported.
     *
     * @param message the failure, for the SOURCE_UNAVAILABLE event
     */
    private void keepValuesReadBefore(ConfigStorageLocation location, LayeredConfigurationInterface layered, String message)
        {
        Map<String, byte[]> previous = recalled((String) location.getHandle());
        EventRecorder.recordSourceUnavailable(ctx, location, "VAULT_READ_FAILED",
                message+((previous != null) ? "; the values read before stay in use" : ""));
        if (previous != null)
            { layered.add(new VaultConfigLayer(location, previous), location); }
        }

    /** keep a copy of what was read, wiping the one before; null forgets the path. */
    private void remember(String path, Map<String, byte[]> data)
        {
        Map<String, byte[]> old;
        synchronized (lastRead)
            { old = (data == null) ? lastRead.remove(path) : lastRead.put(path, deepCopy(data)); }
        wipe(old);
        }

    /** @return a fresh copy of what was read last, for a layer of its own; null if nothing was */
    private Map<String, byte[]> recalled(String path)
        {
        synchronized (lastRead)
            {
            Map<String, byte[]> data = lastRead.get(path);
            return (data == null) ? null : deepCopy(data);
            }
        }

    /** each layer gets arrays of its own: a configuration wipes its layers when closed */
    private static Map<String, byte[]> deepCopy(Map<String, byte[]> data)
        {
        Map<String, byte[]> copy = new HashMap<>();
        for (Map.Entry<String, byte[]> e : data.entrySet())
            { copy.put(e.getKey(), (e.getValue() == null) ? null : e.getValue().clone()); }
        return copy;
        }

    private static void wipe(Map<String, byte[]> data)
        {
        if (data != null)
            {
            for (byte[] buffer : data.values())
                {
                if (buffer != null)
                    { Arrays.fill(buffer, (byte) 0); }
                }
            }
        }

    /** error type and, if the client knows it, the HTTP status; never the exception's message. */
    static String describeReadFailure(Exception e)
        {
        String description = e.getClass().getSimpleName();
        if (e instanceof VaultException && ((VaultException) e).getHttpStatusCode() > 0)
            { description += " (HTTP "+((VaultException) e).getHttpStatusCode()+")"; }
        return description;
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object handle)
        {
        if (!initialized || pollInterval <= 0)
            {
            return false;
            }

        // due every pollIntervalMs, per path: the re-read is the check, and the configurations compare the values, so
        // subscribers are told only when something actually changed
        if (handle == null)
            { return false; }        long now = System.currentTimeMillis();
        Long previous = lastCheck.putIfAbsent(handle, now); // the first question starts the interval
        if ((previous != null) && (now-previous > pollInterval))
            {
            lastCheck.put(handle, now);
            return true;
            }
        return false;
        }

    @Override
    public void triggerChangeCheck(Object handle)
        {
        if (handle != null)
            { lastCheck.put(handle, 0L); } // due at the next check
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configSchema, LayeredConfigurationInterface layeredConfiguration)
        {
        return null;
        }

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        return Collections.emptySet();
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation loc, String k, String f)
        {
        // interim form until MLIB-214: vault:///<engine>/<path>/<key>, characters quoted by the URI constructor.
        // (Up to 0.9.1 the location string went in, and its "[SCOPE]" made every Vault entry URI invalid.)
        String path = "/"+((enginePath == null) ? "" : enginePath+"/")+loc.getHandle()+(((k == null) || k.isEmpty()) ? "" : "/"+k);
        try
            { return new URI("vault", "", path, null, ((f == null) || f.isEmpty()) ? null : f); }
        catch (java.net.URISyntaxException e)
            { return null; } // no URI rather than an exception from a diagnostics call
        }

    /**
     * stops reading and erases the token this instance read from its bootstrap configuration. A token from the
     * spec is erased by the factory, with the spec. The driver's copy (a String) can't be wiped; it is dropped.
     */
    @Override
    public void close()
        {
        synchronized (authLock)
            {
            initialized = false;
            vault = null;
            vaultConfig = null;
            if (bootstrapToken != null)
                {
                bootstrapToken.erase();
                bootstrapToken = null;
                }
            }
        synchronized (lastRead)
            {
            lastRead.values().forEach(VaultConfigStorage::wipe);
            lastRead.clear();
            }
        }

    // for tests
    boolean isInitialized()
        {
        return initialized;
        }

    // for tests
    String getClientToken()
        {
        return (vaultConfig == null) ? null : vaultConfig.getToken();
        }

    private static class VaultConfigLayer implements ConfigLayerInterface
    {
        private final ConfigStorageLocation                location;
        private final Map<String, byte[]>           data;

        public VaultConfigLayer(ConfigStorageLocation location, Map<String, byte[]> data)
            {
            this.location = location;
            this.data = data != null ? new HashMap<>(data) : Collections.emptyMap();
            }

        @Override
        public ConfigEntry getEntry(String hierarchicalKey)
            {
            byte[] value = data.get(hierarchicalKey);
            if (value == null)
                {
                return null;
                }

            SecretValue secretValue = new BasicSecretValue(value, SecretType.PLAIN_TEXT);
            return new SecretConfigEntryLeaf(hierarchicalKey, secretValue, ConfigEntryMetadata.ofLayer(this));
            }

        @Override
        public void erase()
            {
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
        public boolean isWriteable()
            {
            return false;
            }

        @Override
        public boolean isEmpty()
            {
            return data.isEmpty();
            }

        @Override
        public ConfigScope getScope()
            {
            return location.getScope();
            }

        @Override
        public void writeEntry(ConfigEntry entryToWrite)
            {
            throw new UnsupportedOperationException("Vault layer is read-only");
            }

        @Override
        public int flush()
            {
            return 0;
            }

        @Override
        public ConfigStorageLocation getLocation()
            {
            return location;
            }

        @Override
        public int compareTo(ConfigLayerInterface o)
            {
            return getScope().compareTo(o.getScope());
            }

        @Override
        public Iterator<String> tryToGetKeyIterator()
            {
            return data.keySet().iterator();
            }
    }
}
//___EOF___
