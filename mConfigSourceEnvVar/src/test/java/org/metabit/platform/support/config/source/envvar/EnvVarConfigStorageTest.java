package org.metabit.platform.support.config.source.envvar;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.mockito.ArgumentCaptor;

import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EnvVarConfigStorageTest
{
    private EnvVarConfigStorage storage;
    // the interfaces the storage uses: stubbing the implementation class would stub other overloads
    private ConfigFactoryContext context;
    private FactorySettings settings;
    private Map<String, String> envVars;
    private ConfigLoggingInterface logger;

    @BeforeEach
    void setUp()
    {
        envVars = new HashMap<>();
        storage = new EnvVarConfigStorage(envVars);
        context = mock(ConfigFactoryContext.class);
        settings = mock(FactorySettings.class);
        logger = mock(ConfigLoggingInterface.class);

        when(context.getSettings()).thenReturn(settings);
        when(context.getLogger()).thenReturn(logger);
        when(settings.getString(ConfigFeature.APPLICATION_NAME)).thenReturn("MYAPP");
        // the feature's default; Mockito would answer false for an unstubbed Boolean
        when(settings.getBoolean(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE)).thenReturn(Boolean.TRUE);

        storage.init(context);
    }

    /** MLIB-164: without its own search-list location, the storage was never asked by a real factory. */
    @Test
    void initRegistersOneSessionLocation()
        {
        List<ConfigStorageLocation> entries = storage.getDefaultLocations();
        assertEquals(1, entries.size());
        assertEquals(ConfigScope.SESSION, entries.get(0).getScope());
        assertSame(storage, entries.get(0).getStorage());
        }

    /** in test mode, the variables used are named in an INFO line, so a machine-dependent result is traceable; values never appear. */
    @Test
    void testModeLogsVariableNamesNotValues()
        {
        when(settings.getBoolean(ConfigFeature.TEST_MODE)).thenReturn(Boolean.TRUE);
        envVars.put("MYAPP_MYCONFIG_DB_PASSWORD", "hunter2");
        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        storage.updateConfigurationLayers("myconfig", ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null), layeredCfg);

        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(logger).info(message.capture());
        assertTrue(message.getValue().contains("MYAPP_MYCONFIG_DB_PASSWORD"), message.getValue());
        assertFalse(message.getValue().contains("hunter2"), message.getValue());
        }

    @Test
    void noInfoLineOutsideTestMode()
        {
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");
        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        storage.updateConfigurationLayers("myconfig", ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null), layeredCfg);
        verify(logger, never()).info(anyString());
        }

    /** the storage stays active in test mode: it serves the test environment even when the real one is left out. */
    @Test
    void activeInTestModeEvenWithoutRealEnvironment()
        {
        when(settings.getBoolean(ConfigFeature.TEST_MODE)).thenReturn(Boolean.TRUE);
        when(settings.getBoolean(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE)).thenReturn(Boolean.FALSE);
        ConfigStorageProvider provider = (ConfigStorageProvider) new EnvVarModule().describe()
                .getContributions(ConfigModuleDescriptor.ContributionKind.STORAGE).get(0).getSupplier().get();
        assertTrue(provider.test(settings, logger));
        }

    /** test mode: the test environment wins per name over the real one; other real variables stay visible. */
    @Test
    void testEnvironmentOverlaysRealOne() throws ConfigCheckedException
        {
        when(settings.getBoolean(ConfigFeature.TEST_MODE)).thenReturn(Boolean.TRUE);
        when(settings.getObject(ConfigFeature.TEST_ENVIRONMENT, Map.class))
                .thenReturn(Collections.singletonMap("MYAPP_MYCONFIG_SERVER_HOST", "from-test"));
        envVars.put("MYAPP_MYCONFIG_SERVER_HOST", "from-real");
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = readLayer();
        assertEquals("from-test", layer.getEntry("server/host").getValueAsString());
        assertEquals("8080", layer.getEntry("server/port").getValueAsString());
        }

    /** test mode with the real environment left out: only the test environment is read. */
    @Test
    void testEnvironmentAloneWhenRealOneIsLeftOut() throws ConfigCheckedException
        {
        when(settings.getBoolean(ConfigFeature.TEST_MODE)).thenReturn(Boolean.TRUE);
        when(settings.getBoolean(EnvVarFeatures.REAL_ENVIRONMENT_IN_TEST_MODE)).thenReturn(Boolean.FALSE);
        when(settings.getObject(ConfigFeature.TEST_ENVIRONMENT, Map.class))
                .thenReturn(Collections.singletonMap("MYAPP_MYCONFIG_SERVER_HOST", "from-test"));
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = readLayer();
        assertEquals("from-test", layer.getEntry("server/host").getValueAsString());
        assertNull(layer.getEntry("server/port"));
        }

    /** outside test mode, the test environment is ignored. */
    @Test
    void testEnvironmentIgnoredOutsideTestMode() throws ConfigCheckedException
        {
        when(settings.getObject(ConfigFeature.TEST_ENVIRONMENT, Map.class))
                .thenReturn(Collections.singletonMap("MYAPP_MYCONFIG_SERVER_HOST", "from-test"));
        envVars.put("MYAPP_MYCONFIG_SERVER_HOST", "from-real");
        assertEquals("from-real", readLayer().getEntry("server/host").getValueAsString());
        }

    private org.metabit.platform.support.config.interfaces.ConfigLayerInterface readLayer()
        {
        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null);
        storage.updateConfigurationLayers("myconfig", location, layeredCfg);
        ArgumentCaptor<org.metabit.platform.support.config.interfaces.ConfigLayerInterface> layerCaptor =
                ArgumentCaptor.forClass(org.metabit.platform.support.config.interfaces.ConfigLayerInterface.class);
        verify(layeredCfg).add(layerCaptor.capture(), eq(location));
        return layerCaptor.getValue();
        }

    @Test
    void testBasicRead() throws ConfigCheckedException
    {
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");
        envVars.put("MYAPP_MYCONFIG_SERVER_HOST", "localhost");

        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null);

        storage.updateConfigurationLayers("myconfig", location, layeredCfg);

        ArgumentCaptor<org.metabit.platform.support.config.interfaces.ConfigLayerInterface> layerCaptor = ArgumentCaptor.forClass(org.metabit.platform.support.config.interfaces.ConfigLayerInterface.class);
        verify(layeredCfg).add(layerCaptor.capture(), eq(location));

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = layerCaptor.getValue();
        assertNotNull(layer.getEntry("server/port"));
        assertEquals("8080", layer.getEntry("server/port").getValueAsString());
        assertEquals("localhost", layer.getEntry("server/host").getValueAsString());
    }

    @Test
    void testNamingConventions() throws ConfigCheckedException
    {
        envVars.put("MYAPP_MYCONFIG_NESTED_KEY_HERE", "value");
        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null);

        storage.updateConfigurationLayers("myconfig", location, layeredCfg);

        ArgumentCaptor<org.metabit.platform.support.config.interfaces.ConfigLayerInterface> layerCaptor = ArgumentCaptor.forClass(org.metabit.platform.support.config.interfaces.ConfigLayerInterface.class);
        verify(layeredCfg).add(layerCaptor.capture(), eq(location));

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = layerCaptor.getValue();
        assertEquals("value", layer.getEntry("nested/key/here").getValueAsString());
    }

    private org.metabit.platform.support.config.interfaces.ConfigLayerInterface openLayer()
    {
        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null);
        storage.updateConfigurationLayers("myconfig", location, layeredCfg);
        ArgumentCaptor<org.metabit.platform.support.config.interfaces.ConfigLayerInterface> layerCaptor = ArgumentCaptor.forClass(org.metabit.platform.support.config.interfaces.ConfigLayerInterface.class);
        verify(layeredCfg).add(layerCaptor.capture(), eq(location));
        return layerCaptor.getValue();
    }

    private static List<String> keysOf(org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer)
    {
        List<String> keys = new ArrayList<>();
        layer.tryToGetKeyIterator().forEachRemaining(keys::add);
        Collections.sort(keys);
        return keys;
    }

    /** MLIB-138: "db/host" and "db_host" used to share one variable. */
    @Test
    void underscoreInKeyDoesNotCollideWithSeparator() throws ConfigCheckedException
    {
        envVars.put("MYAPP_MYCONFIG_DB_HOST", "separated");
        envVars.put("MYAPP_MYCONFIG_DB__HOST", "underscored");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
        assertEquals("separated", layer.getEntry("db/host").getValueAsString());
        assertEquals("underscored", layer.getEntry("db_host").getValueAsString());
    }

    @Test
    void underscoreKeyIsNotReadFromTheSeparatorVariable()
    {
        envVars.put("MYAPP_MYCONFIG_DB_HOST", "separated");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
        assertNull(layer.getEntry("db_host"));
    }

    @Test
    void enumeratedKeysMatchTheLookup() throws ConfigCheckedException
    {
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");
        envVars.put("MYAPP_MYCONFIG_MAX__CONNECTIONS", "5");
        envVars.put("MYAPP_MYCONFIG_POOL_IDLE__TIMEOUT_UNIT", "s");
        envVars.put("OTHERAPP_MYCONFIG_SERVER_PORT", "1");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
        List<String> keys = keysOf(layer);
        assertEquals(Arrays.asList("max_connections", "pool/idle_timeout/unit", "server/port"), keys);
        for (String key : keys)
            { assertNotNull(layer.getEntry(key), key); }
    }

    /** In a Turkish locale, toUpperCase() without Locale.ROOT turns 'i' into a dotted capital I. */
    @Test
    void namesAreMappedIndependentlyOfTheDefaultLocale() throws ConfigCheckedException
    {
        Locale previous = Locale.getDefault();
        Locale.setDefault(new Locale("tr", "TR"));
        try
            {
            when(settings.getString(ConfigFeature.APPLICATION_NAME)).thenReturn("minimal");
            envVars.put("MINIMAL_MYCONFIG_LIMITS_IDLE", "7");

            org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
            assertEquals("7", layer.getEntry("limits/idle").getValueAsString());
            assertEquals(Collections.singletonList("limits/idle"), keysOf(layer));
            }
        finally
            {
            Locale.setDefault(previous);
            }
    }

    /** a variable in the naming of 0.8.16 and before is not used for the key with an underscore, and since 0.9.0 not reported either. */
    @Test
    void variableInOldNamingIsNotUsed() throws Exception
    {
        envVars.put("MYAPP_MYCONFIG_MAX_CONNECTIONS", "value-that-must-not-appear");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
        assertNull(layer.getEntry("max_connections"));
        assertEquals("value-that-must-not-appear", layer.getEntry("max/connections").getValueAsString());
        verify(logger, never()).warn(anyString());
    }

    /** Lookup is by UPPER CASE name; a lower-case variable must not produce a layer that finds nothing. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void lowerCaseVariableIsNotPartOfTheLayer()
    {
        envVars.put("myapp_myconfig_server_port", "8080");

        LayeredConfigurationInterface layeredCfg = mock(LayeredConfigurationInterface.class);
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.SESSION, storage, null, null);
        storage.updateConfigurationLayers("myconfig", location, layeredCfg);
        verify(layeredCfg, never()).add(any(), any());
    }

    /** Only the prefix used to be compared; MYAPP_MYCONFIG_Server_Port was listed as a key the lookup cannot read. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void mixedCaseVariableIsNotListed() throws ConfigCheckedException
    {
        envVars.put("MYAPP_MYCONFIG_SERVER_PORT", "8080");
        envVars.put("MYAPP_MYCONFIG_Server_Host", "db");

        org.metabit.platform.support.config.interfaces.ConfigLayerInterface layer = openLayer();
        List<String> keys = keysOf(layer);
        assertEquals(Collections.singletonList("server/port"), keys);
        for (String key : keys)
            { assertNotNull(layer.getEntry(key), key); }
        assertNull(layer.getEntry("server/host"));
    }
}
