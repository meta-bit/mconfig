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
package org.metabit.platform.support.config.source.zookeeper;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.framework.recipes.cache.ChildData;
import org.apache.curator.framework.recipes.cache.CuratorCache;
import org.apache.curator.framework.recipes.cache.CuratorCacheListener;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.ParseProblemReporter;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Experimental ZooKeeper configuration storage.
 * <p/>
 * This storage currently uses a BLOB-based approach (one ZNode = one full config file).
 * A tree-based design (hierarchical ZNodes = hierarchical keys) is planned.
 */
public class ZooKeeperConfigStorage implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "zookeeper";

    private       ConfigLoggingInterface       logger;
    private       ConfigFactoryContext         ctx;
    private       List<ConfigStorageLocation>  postInitLocations = Collections.emptyList();
    private       CuratorFramework             client;
    private       String                       rootPath;
    private       boolean                      initialized  = false;
    private final Map<String, CuratorCache>    caches       = new ConcurrentHashMap<>();
    private final Set<String>                  changedPaths = Collections.newSetFromMap(new ConcurrentHashMap<>());

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    /**
     * may the storage run with these settings: not in test mode, unless BYPASS_TEST is set, so tests reach a real
     * ensemble only when intended. The provider's test() (ZooKeeperModule).
     *
     * @param settings settings to use
     * @param logger   logger to use
     * @return false in test mode without BYPASS_TEST
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return !(Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)) && !Boolean.TRUE.equals(settings.getBoolean(ZooKeeperFeatures.BYPASS_TEST)));
        }

    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.logger = ctx.getLogger();
        this.ctx = ctx;
        return true;
        }

    /**
     * read a single optional bootstrap setting. A missing entry yields null (also with EXCEPTION_ON_MISSING_ENTRY),
     * so the caller falls back to the ZooKeeperFeatures setting; an invalid value is logged and treated the same way.
     */
    private <T> T readBootstrapSetting(Configuration config, String key, Function<String, T> getter)
        {
        try
            {
            return getter.apply(key);
            }
        catch (ConfigException e)
            {
            if (e.getReason() != ConfigException.ConfigExceptionReason.NO_MATCHING_ENTRY)
                { logger.warn("ZooKeeper: ignoring invalid bootstrap setting "+key+": "+LogSafe.text(e.getMessage())); }
            return null;
            }
        }

    @Override
    public void postInit(BootstrapConfigContext bootstrapCtx)
        {
        FactorySettings settings = ctx.getSettings();

        String bootstrapName = settings.getString(ZooKeeperFeatures.BOOTSTRAP_CONFIG_NAME);
        // Scope is restricted to local sources to prevent circular reads against this (not yet initialized) storage.
        Configuration bootstrapConfig;
        try
            {
            bootstrapConfig = bootstrapCtx.getRestrictedConfig(bootstrapName, EnumSet.of(ConfigScope.PRODUCT, ConfigScope.HOST, ConfigScope.USER, ConfigScope.APPLICATION));
            }
        catch (Exception e)
            {
            logger.info("ZooKeeper bootstrap config '"+LogSafe.text(bootstrapName)+"' not found, skipping ZooKeeper storage activation.");
            return;
            }

        // connection settings only from the bootstrap configuration; defaults from the module's schema (MLIB-183)
        String connectString = readBootstrapSetting(bootstrapConfig, "connectString", bootstrapConfig::getString);
        if (connectString == null || connectString.isEmpty())
            {
            logger.debug("ZooKeeper connect string not found, ZooKeeper storage remains inactive.");
            return;
            }
        this.rootPath = readBootstrapSetting(bootstrapConfig, "rootPath", bootstrapConfig::getString);
        Integer sessionTimeout = readBootstrapSetting(bootstrapConfig, "sessionTimeoutMs", bootstrapConfig::getInteger);
        Integer retryBaseSleepMs = readBootstrapSetting(bootstrapConfig, "retryBaseSleepMs", bootstrapConfig::getInteger);
        Integer retryMaxRetries = readBootstrapSetting(bootstrapConfig, "retryMaxRetries", bootstrapConfig::getInteger);
        if ((rootPath == null) || (sessionTimeout == null) || (retryBaseSleepMs == null) || (retryMaxRetries == null))
            {
            logger.warn("ZooKeeper storage inactive: settings missing in the bootstrap configuration '"+LogSafe.text(bootstrapName)
                    +"' (is the module's schema missing? see the SCHEMA_ERROR event)");
            return;
            }

        try
            {
            this.client = CuratorFrameworkFactory.builder()
                    .connectString(connectString)
                    .sessionTimeoutMs(sessionTimeout)
                    .retryPolicy(new ExponentialBackoffRetry(retryBaseSleepMs, retryMaxRetries))
                    .build();
            this.client.start();
            this.initialized = true;
            logger.info("ZooKeeper storage activated, connected to "+LogSafe.text(connectString));

            // locations for CLUSTER and ORGANIZATION scopes, known only now (root path from the bootstrap
            // configuration); the factory takes them through getPostInitLocations(). Handle: the znode path
            List<ConfigStorageLocation> locations = new ArrayList<>(Arrays.asList(
                    ConfigStorageLocations.of(ConfigScope.CLUSTER, this, null, rootPath+"/cluster"),
                    ConfigStorageLocations.of(ConfigScope.ORGANIZATION, this, null, rootPath+"/organization")));
            // locations keyed by facts (MLIB-158): each host, role and zone reads its own node. Key forms follow the
            // RFC 1123 host-name rules (no "/", "." or ".." as a whole), so they are safe as znode names. Registered
            // after /cluster, so a role's node ranks above the cluster-wide one. ZooKeeper is a SHARED storage: a
            // keyed node is written only if its fact is STABLE.
            if (!Boolean.FALSE.equals(readBootstrapSetting(bootstrapConfig, "keyedLocations", bootstrapConfig::getBoolean)))
                {
                final String root = rootPath;
                locations.add(ConfigStorageLocations.keyed(ConfigScope.HOST, this, null, ConfigFactKey.HOST, root+"/hosts/{host}", form->root+"/hosts/"+form));
                locations.add(ConfigStorageLocations.keyed(ConfigScope.CLUSTER, this, null, ConfigFactKey.ROLE, root+"/roles/{role}", form->root+"/roles/"+form));
                locations.add(ConfigStorageLocations.keyed(ConfigScope.CLOUD, this, null, ConfigFactKey.ZONE, root+"/zones/{zone}", form->root+"/zones/"+form));
                }
            this.postInitLocations = locations;
            }
        catch (Exception e)
            {
            logger.error("Failed to initialize ZooKeeper client", e);
            }
        }

    /** {@inheritDoc} CLUSTER and ORGANIZATION below the root path, once connected; none if inactive. */
    @Override
    public List<ConfigStorageLocation> getPostInitLocations()
        {
        return postInitLocations;
        }

    @Override
    public void close()
        {
        for (CuratorCache cache : caches.values())
            {
            cache.close();
            }
        caches.clear();
        if (client != null)
            {
            client.close();
            }
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return true;
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        // characters quoted by the URI constructor: znode names may hold spaces and other characters URI.create refuses
        // (interim form until MLIB-214)
        String znode = znodePath(configLocation);
        String path = (znode.startsWith("/") ? znode : "/"+znode)+(((key == null) || key.isEmpty()) ? "" : "/"+key);
        try
            { return new URI("zookeeper", "", path, null, ((optionalFragment == null) || optionalFragment.isEmpty()) ? null : optionalFragment); }
        catch (java.net.URISyntaxException e)
            { return null; } // no URI rather than an exception from a diagnostics call
        }

    /** the znode path of a location: its handle */
    private static String znodePath(ConfigStorageLocation location)
        {
        return String.valueOf(location.getHandle());
        }

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation location, LayeredConfigurationInterface layeredCfg)
        {
        if (!initialized) return;

        String path = znodePath(location)+"/"+sanitizedConfigName;

        // Ensure we have a cache/watcher for this path if we're in SERVICE mode (implied by checking for updates)
        ensureWatcher(path);

        try
            {
            byte[] data = null;
            CuratorCache cache = caches.get(path);
            if (cache != null)
                {
                Optional<ChildData> childData = cache.get(path);
                if (childData.isPresent())
                    {
                    data = childData.get().getData();
                    }
                }

            if (data == null) // Fallback to direct read if not in cache yet
                {
                if (client.checkExists().forPath(path) != null)
                    {
                    data = client.getData().forPath(path);
                    }
                }

            if (data != null && data.length > 0)
                {
                // **format detection heuristics**
                // For now, we assume JSON if it starts with { or [, otherwise Properties.
                // Ideally, we'd check all formats, but this is a simplified experimental version.

                // Find first non-whitespace byte
                int firstByte = -1;
                for (byte b : data)
                    {
                    if (b > 32) // skip space, tab, newline, etc.
                        {
                        firstByte = b&0xFF;
                        break;
                        }
                    }

                ConfigFormatInterface format;
                if (firstByte == '{' || firstByte == '[')
                    {
                    format = layeredCfg.getContext().getConfigFormats().get("JSON");
                    if (format == null) format = layeredCfg.getContext().getConfigFormats().get("JSONwithJackson");
                    if (format == null) format = layeredCfg.getContext().getConfigFormats().get("json");
                    }
                else
                    {
                    format = layeredCfg.getContext().getConfigFormats().get("properties");
                    if (format == null) format = layeredCfg.getContext().getConfigFormats().get("PROPERTIES");
                    }

                if (format instanceof ConfigFileFormatInterface)
                    {
                    // Use the znode path as the storage instance handle, so we can track changes properly
                    ConfigStorageLocation nodeLocation = location.child((ConfigFormatInterface) format, path);
                    try
                        {
                        ConfigLayerInterface layer = ((ConfigFileFormatInterface) format).readStream(new java.io.ByteArrayInputStream(data), nodeLocation);
                        layeredCfg.add(layer, layer.getLocation());
                        }
                    catch (ConfigParseException ex)
                        {
                        // a ZooKeeper node is no secret store; the schema decides whether the parser's text may be shown
                        ParseProblemReporter.report(ex, nodeLocation, layeredCfg, false);
                        }
                    }
                }
            }
        catch (Exception e)
            {
            logger.error("Error reading from ZooKeeper at "+LogSafe.text(path), e);
            }
        }

    /**
     * Check if the configuration has changed since the last check.
     * <p/>
     * LESSONS LEARNED (Real-time updates):
     * 1. Handle Mapping: mConfig passes different types of handles depending on where the check is triggered.
     * - Location handles (String path) for top-level search list checks.
     * - Stream handles (InputStream) when checking specific instantiated layers.
     * 2. Re-read Triggering: Returning 'true' here causes mConfig to call updateConfigurationLayers again.
     * 3. Cache Consistency: After a change is detected, we must clear the local change tracking to avoid
     * infinite update loops, while ensuring the re-read gets the latest data from ZooKeeper.
     */
    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        String path = null;
        if (storageInstanceHandle instanceof String)
            {
            path = (String) storageInstanceHandle;
            }
        else if (storageInstanceHandle instanceof java.io.InputStream)
            {
            // Fallback for stream-based handles: if ANY watched path in this storage changed, 
            // signal a potential change to trigger re-evaluation of the layer.
            boolean anyChanged = !changedPaths.isEmpty();
            if (anyChanged)
                {
                changedPaths.clear(); // Prevent infinite re-read loops
                logger.info("CHANGE detected in ZooKeeper (stream handle matched)");
                return true;
                }
            return false;
            }

        if (path != null)
            {
            // Exact path match
            boolean changed = changedPaths.remove(path);

            // Directory/Prefix match (if handle is a location root)
            if (!changed)
                {
                Iterator<String> it = changedPaths.iterator();
                while (it.hasNext())
                    {
                    String changedPath = it.next();
                    if (changedPath.startsWith(path))
                        {
                        it.remove();
                        changed = true;
                        break;
                        }
                    }
                }

            if (changed)
                {
                logger.info("CHANGE detected in ZooKeeper path "+LogSafe.text(path));
                }
            return changed;
            }
        return false;
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        if (storageInstanceHandle instanceof String)
            {
            changedPaths.add((String) storageInstanceHandle);
            }
        }

    private void ensureWatcher(String path)
        {
        caches.computeIfAbsent(path, p->
            {
            logger.debug("Creating ZooKeeper watcher for "+LogSafe.text(p));
            CuratorCache cache = CuratorCache.build(client, p, CuratorCache.Options.SINGLE_NODE_CACHE);
            // the cache reports its initial load as creations: that is what was just read, no change (since 0.9.1)
            java.util.concurrent.atomic.AtomicBoolean loaded = new java.util.concurrent.atomic.AtomicBoolean();
            cache.listenable().addListener(CuratorCacheListener.builder()
                    .forInitialized(()->loaded.set(true))
                    .forChanges((oldNode, newNode)->
                        {
                        logger.debug("ZooKeeper node changed: "+LogSafe.text(p));
                        changedPaths.add(p);
                        })
                    .forCreates(node->
                        {
                        if (!loaded.get())
                            { return; }
                        logger.debug("ZooKeeper node created: "+LogSafe.text(p));
                        changedPaths.add(p);
                        })
                    .forDeletes(node->
                        {
                        logger.debug("ZooKeeper node deleted: "+LogSafe.text(p));
                        changedPaths.add(p);
                        })
                    .build());
            cache.start();
            return cache;
            });
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        {
        return null; // Writing not yet fully implemented in this experimental version
        }

    // updateBlobConfigurations: the default (nothing); not implemented for ZooKeeper yet

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        if (!initialized) return Collections.emptySet();
        String path = znodePath(location);
        try
            {
            if (client.checkExists().forPath(path) != null)
                {
                List<String> children = client.getChildren().forPath(path);
                Set<ConfigDiscoveryInfo> result = new HashSet<>();
                for (String child : children)
                    {
                    result.add(new ConfigDiscoveryInfo(child, location.getScope(), getURIforConfigLocation(location, child, null), "unknown", true));
                    }
                return result;
                }
            }
        catch (Exception e)
            {
            logger.error("Error listing ZooKeeper configurations at "+LogSafe.text(path), e);
            }
        return Collections.emptySet();
        }

}
