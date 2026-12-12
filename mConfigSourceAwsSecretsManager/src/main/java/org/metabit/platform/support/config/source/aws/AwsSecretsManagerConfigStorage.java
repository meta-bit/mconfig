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
package org.metabit.platform.support.config.source.aws;

import org.metabit.library.format.json.JsonStreamParser;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * one AWS Secrets Manager client, as a storage instance. The default instance takes its region from the bootstrap
 * configuration ({@code aws.properties}) or the SDK's default chain; one created for an {@link AwsSource} with a
 * region uses that. Credentials always come from the SDK's default chain; mConfig handles none.
 */
public final class AwsSecretsManagerConfigStorage implements ConfigStorageInstance
{
    /** the storage ID */
    public static final String STORAGE_ID = "aws-secrets";
    // instance parameter: the bootstrap-configuration key an AwsSource may set
    static final String P_REGION = "region";
    private volatile SecretsManagerClient  client;
    private ConfigLoggingInterface         logger;
    private ConfigFactoryContext           ctx;
    private long                   lastCheck    = 0;
    private long                   pollInterval;
    private volatile boolean       initialized  = false;
    private final String           instanceID;
    private final String           region; // from the spec; null: from the bootstrap configuration

    /** the default instance: everything from the bootstrap configuration. */
    AwsSecretsManagerConfigStorage()
        {
        this(STORAGE_ID, null);
        }

    /**
     * @param instanceID an ID for diagnostics
     * @param region     the region from the spec; null to take it from the bootstrap configuration
     */
    AwsSecretsManagerConfigStorage(String instanceID, String region)
        {
        this.instanceID = instanceID;
        this.region = region;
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
     * the provider's test(): not in test mode, unless {@code AWS_SECRETS_BYPASS_TEST} is set.
     *
     * @param settings the factory's settings
     * @param logger   unused
     * @return true if AWS Secrets Manager may be used
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return !Boolean.TRUE.equals(settings.getBoolean(ConfigFeature.TEST_MODE)) || Boolean.TRUE.equals(settings.getBoolean(AwsFeatures.BYPASS_TEST));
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
        // Scope is restricted to local sources to prevent circular reads against this (not yet initialized) storage.
        String bootstrapName = ctx.getSettings().getString(AwsFeatures.BOOTSTRAP_CONFIG_NAME);
        Configuration cfg = bootstrapCtx.getRestrictedConfig(bootstrapName, EnumSet.of(ConfigScope.PRODUCT, ConfigScope.HOST, ConfigScope.USER, ConfigScope.APPLICATION));
        try
            {
            // optional: without a region, the SDK's default region chain applies (as the schema documents)
            String effectiveRegion = (region != null) ? region : optString(cfg, P_REGION);
            if (effectiveRegion != null)
                {
                this.client = SecretsManagerClient.builder()
                        .region(Region.of(effectiveRegion))
                        .build();
                }
            else
                {
                this.client = SecretsManagerClient.builder().build();
                }
            
            this.pollInterval = cfg.getLong("pollIntervalMs");
            this.initialized = true;
            }
        catch (Exception e)
            {
            EventRecorder.recordSourceUnavailable(ctx, null, "AWS_SECRETS_INIT_FAILED",
                    "AWS Secrets Manager client failed to start: "+LogSafe.text(e.getMessage()));
            }
        }

    @Override
    public void updateConfigurationLayers(String name, ConfigStorageLocation location, LayeredConfigurationInterface layered)
        {
        SecretsManagerClient client = this.client;
        if (!initialized || (client == null) || (location.getStorage() != this))
            {
            return;
            }
        if (!(location.getHandle() instanceof String))
            {
            EventRecorder.recordSourceUnavailable(ctx, location, "AWS_SECRETS_READ_FAILED",
                    "AWS Secrets Manager location without a secret ID: '"+LogSafe.text(location.toLocationString())+"'");
            return;
            }
        String secretId = (String) location.getHandle();
        try
            {
            GetSecretValueRequest request = GetSecretValueRequest.builder()
                    .secretId(secretId)
                    .build();
            GetSecretValueResponse response = client.getSecretValue(request);

            Map<String, byte[]> data = null;
            if (response.secretBinary() != null)
                {
                data = new HashMap<>();
                data.put("value", response.secretBinary().asByteArray());
                }
            else
                {
                String secretString = response.secretString();
                if (secretString != null)
                    {
                    if (secretString.trim().startsWith("{"))
                        {
                        data = parseJsonToBytes(secretString);
                        }
                    else
                        {
                        data = new HashMap<>();
                        data.put("value", secretString.getBytes(StandardCharsets.UTF_8));
                        }
                    }
                }

            if (data != null)
                {
                layered.add(new AwsSecretsManagerConfigLayer(location, data), location);
                }
            }
        catch (ResourceNotFoundException e)
            {
            if (logger != null)
                {
                logger.debug("AWS Secret '"+LogSafe.text(secretId)+"' does not exist");
                }
            }
        catch (Exception e)
            {
            EventRecorder.recordSourceUnavailable(ctx, location, "AWS_SECRETS_READ_FAILED",
                    "AWS Secret '"+LogSafe.text(secretId)+"' could not be read: "+LogSafe.text(e.getMessage()));
            }
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object handle)
        {
        if (!initialized || pollInterval <= 0)
            {
            return false;
            }

        // AWS polling
        long now = System.currentTimeMillis();
        if (now - lastCheck > pollInterval)
            {
            lastCheck = now;
            return true; // Trigger re-read
            }
        return false;
        }

    @Override
    public void triggerChangeCheck(Object handle)
        {
        lastCheck = 0;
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
        return URI.create("aws-secrets://" + loc.toLocationString() + "/" + k);
        }

    @Override
    public void close()
        {
        initialized = false;
        SecretsManagerClient c = this.client;
        this.client = null;
        if (c != null)
            {
            c.close();
            }
        }

    // for tests
    boolean isInitialized()
        {
        return initialized;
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

    private Map<String, byte[]> parseJsonToBytes(String json)
        {
        Map<String, byte[]> data = new HashMap<>();
        // a nested object or an array makes the secret "not flat"; before 0.9.0 its leaves were flattened into one level,
        // where same-named leaves overwrote each other (MLIB-160)
        boolean[] notFlat = {false};
        try
            {
            JsonStreamParser.parseJson(json, new JsonStreamParser.JsonStreamConsumer()
            {
                private String currentKey;
                private int depth;

                @Override public void consumeObjectEntryStart(int line, int column, int level, String key) { currentKey = key; }
                @Override public void consumeObjectEntryEnd(int line, int column, int level) { currentKey = null; }
                @Override public void consumeString(int line, int column, int level, String string) { if (currentKey != null) data.put(currentKey, string.getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeNumberInteger(int line, int column, int level, int i) { if (currentKey != null) data.put(currentKey, String.valueOf(i).getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeNumberLong(int line, int column, int level, long l) { if (currentKey != null) data.put(currentKey, String.valueOf(l).getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeNumberDouble(int line, int column, int level, double v) { if (currentKey != null) data.put(currentKey, String.valueOf(v).getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeTrue(int line, int column, int level) { if (currentKey != null) data.put(currentKey, "true".getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeFalse(int line, int column, int level) { if (currentKey != null) data.put(currentKey, "false".getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeNull(int line, int column, int level) { if (currentKey != null) data.put(currentKey, null); }
                @Override public void consumeNumberBigInteger(int line, int column, int level, java.math.BigInteger bigInteger) { if (currentKey != null) data.put(currentKey, bigInteger.toString().getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeNumberBigDecimal(int line, int column, int level, java.math.BigDecimal bigDecimal) { if (currentKey != null) data.put(currentKey, bigDecimal.toString().getBytes(StandardCharsets.UTF_8)); }
                @Override public void consumeObjectStart(int line, int column, int level) { if (++depth > 1) notFlat[0] = true; }
                @Override public void consumeObjectEnd(int line, int column, int level) { depth--; }
                @Override public void consumeArrayStart(int line, int column, int level) { notFlat[0] = true; }
                @Override public void consumeArrayEnd(int line, int column, int level) {}
            });
            }
        catch (Exception e)
            {
            notFlat[0] = true; // not valid JSON: never keep the keys parsed before the error (before 0.9.0 it did)
            }
        if (notFlat[0])
            {
            // documented: a secret that is not a flat JSON object is taken whole, under the key "value"
            for (byte[] buffer : data.values())
                {
                if (buffer != null) java.util.Arrays.fill(buffer, (byte) 0);
                }
            data.clear();
            data.put("value", json.getBytes(StandardCharsets.UTF_8));
            }
        return data;
        }

    private static class AwsSecretsManagerConfigLayer implements ConfigLayerInterface
    {
        private final ConfigStorageLocation      location;
        private final Map<String, byte[]> data;

        public AwsSecretsManagerConfigLayer(ConfigStorageLocation location, Map<String, byte[]> data)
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
            throw new UnsupportedOperationException("AWS layer is read-only");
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
