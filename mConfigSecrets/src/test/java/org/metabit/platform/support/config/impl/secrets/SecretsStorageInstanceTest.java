package org.metabit.platform.support.config.impl.secrets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.SecretConfigEntry;
import org.metabit.platform.support.config.spi.SecretConfigEntryLeaf;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * the secrets adapter's storage instance against a fake backend: the rules of MLIB-152 (F1–F6), absent vs. unavailable.
 */
class SecretsStorageInstanceTest
{
    /** a backend: secrets per configuration name; switches for failures and writing. */
    static final class FakeBackend implements ConfigSecretsInstance
    {
        final Map<String, Map<String, String>> secrets = new HashMap<>();
        final List<String>                     writes  = new ArrayList<>();
        boolean failLookup, failListing, writeable, canList = true, closed;
        String  leakyFailure; // a lookup failure whose message quotes a secret

        void put(String config, String key, String value) { secrets.computeIfAbsent(config, c->new HashMap<>()).put(key, value); }

        @Override public String getInstanceID() { return "fake@one"; }

        @Override
        public SecretValue lookup(String configName, String key) throws ConfigCheckedException
            {
            if (leakyFailure != null)
                { throw new IllegalStateException(leakyFailure); }
            if (failLookup)
                { throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE); } // any reason
            String v = secrets.getOrDefault(configName, Map.of()).get(key);
            return (v == null) ? null : new BasicSecretValue(v.getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
            }

        @Override
        public Optional<Set<String>> listKeys(String configName) throws ConfigCheckedException
            {
            if (failListing)
                { throw new IllegalStateException("backend gone"); }
            return canList ? Optional.of(new HashSet<>(secrets.getOrDefault(configName, Map.of()).keySet())) : Optional.empty();
            }

        @Override public boolean isWriteable() { return writeable; }

        @Override
        public void write(String configName, String key, SecretValue value)
            { writes.add(configName+"/"+key+"="+new String(value.getValue(), StandardCharsets.UTF_8)); }

        @Override public void close() { closed = true; }
    }

    private FakeBackend            backend;
    private SecretsStorageInstance instance;
    private ConfigEventList        events;
    private ConfigLoggingInterface logger;

    @BeforeEach
    void setUp() throws ConfigCheckedException
        {
        backend = new FakeBackend();
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("fake");
        when(provider.open(any(), any())).thenReturn(backend);
        instance = new SecretsStorageInstance(provider, StorageCategory.SECRET_STORE_LOCAL, StorageInstanceSpec.builder("fake").build());
        events = new ConfigEventList(100);
        logger = mock(ConfigLoggingInterface.class);
        ConfigFactoryContext ctx = mock(ConfigFactoryContext.class);
        when(ctx.getSettings()).thenReturn(FactorySettings.of(Map.of()));
        when(ctx.getEvents()).thenReturn(events);
        when(ctx.getLogger()).thenReturn(logger);
        assertTrue(instance.init(ctx));
        instance.postInit(mock(BootstrapConfigContext.class));
        }

    private ConfigLayerInterface layerFor(String configName)
        {
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.USER, instance, null, null);
        LayeredConfigurationInterface layered = mock(LayeredConfigurationInterface.class);
        instance.updateConfigurationLayers(configName, location, layered);
        org.mockito.ArgumentCaptor<ConfigLayerInterface> captor = org.mockito.ArgumentCaptor.forClass(ConfigLayerInterface.class);
        verify(layered).add(captor.capture(), eq(location));
        return captor.getValue();
        }

    private long unavailableEvents()
        { return events.stream().filter(e->e.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE).count(); }

    @Test
    void f1LookupsArePerConfiguration() throws ConfigCheckedException
        {
        backend.put("db", "password", "db-secret");
        backend.put("mail", "password", "mail-secret");
        assertEquals("db-secret", layerFor("db").getEntry("password").getValueAsString());
        assertEquals("mail-secret", layerFor("mail").getEntry("password").getValueAsString());
        assertInstanceOf(SecretConfigEntry.class, layerFor("db").getEntry("password"));
        }

    @Test
    void absentIsNullWithoutAReport()
        {
        assertNull(layerFor("db").getEntry("nothing"));
        assertEquals(0, unavailableEvents());
        }

    @Test
    void f2NoSilentWrites() throws ConfigCheckedException
        {
        ConfigLayerInterface layer = layerFor("db");
        assertFalse(layer.isWriteable());
        assertFalse(instance.isGenerallyWriteable());
        SecretConfigEntryLeaf entry = new SecretConfigEntryLeaf("password", new BasicSecretValue("x".getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT),
                ConfigEntryMetadata.ofLayer(layer));
        ConfigCheckedException e = assertThrows(ConfigCheckedException.class, ()->layer.writeEntry(entry));
        assertEquals(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE, e.getReason());

        backend.writeable = true;
        layer.writeEntry(entry);
        assertEquals(List.of("db/password=x"), backend.writes, "the write reaches the backend, per configuration");
        }

    @Test
    void f4LocationAndUriNameTheInstance()
        {
        ConfigStorageLocation location = ConfigStorageLocations.of(ConfigScope.USER, instance, null, null);
        assertEquals("fake@one", instance.getInstanceID());
        assertTrue(location.toLocationString().contains("fake@one"), location.toLocationString());
        assertEquals("mconfig-secrets:/fake@one/db/password", instance.getURIforConfigLocation(location, "db/password", null).toString());
        }

    @Test
    void f5CloseClosesTheBackend()
        {
        instance.close();
        assertTrue(backend.closed);
        instance.close(); // twice is harmless
        }

    @Test
    void f6FailuresAreReportedNotTakenAsAbsentOrEmpty()
        {
        ConfigLayerInterface layer = layerFor("db");
        backend.failLookup = true;
        for (int i = 0; i < 3; i++)
            { assertNull(layer.getEntry("password")); }
        assertEquals(1, unavailableEvents(), "a SOURCE_UNAVAILABLE event");
        verify(logger, times(1)).warn(anyString()); // reported once until it answers again
        backend.failLookup = false;
        assertNull(layer.getEntry("password")); // answers: absent
        backend.failLookup = true;
        layer.getEntry("password");
        verify(logger, times(2)).warn(anyString()); // (the event list de-duplicates the identical event)

        backend.failListing = true;
        assertFalse(layer.isEmpty(), "a failed listing is not \"empty\"");
        assertNull(layer.tryToGetKeyIterator());
        }

    @Test
    void afterCloseALayerReadsNothingAndReportsNothing()
        {
        backend.put("db", "password", "db-secret");
        ConfigLayerInterface layer = layerFor("db"); // held by a configuration beyond the factory's close
        instance.close();
        backend.failLookup = true; // would be reported, were the backend still asked
        assertNull(layer.getEntry("password"));
        assertEquals(0, unavailableEvents());
        assertFalse(layer.isWriteable() && instance.isGenerallyWriteable());
        }

    @Test
    void aFailureMessageThatQuotesASecretIsNotLogged()
        {
        backend.leakyFailure = "token=hunter2 rejected";
        assertNull(layerFor("db").getEntry("password"));
        org.mockito.ArgumentCaptor<String> warned = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger, atLeastOnce()).warn(warned.capture());
        assertTrue(warned.getAllValues().stream().noneMatch(w->w.contains("hunter2")), warned.getAllValues().toString());
        assertTrue(events.stream().noneMatch(e->String.valueOf(e.getMessage()).contains("hunter2")));
        }

    @Test
    void openReturningNothingIsReported() throws ConfigCheckedException
        {
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("empty");
        when(provider.open(any(), any())).thenReturn(null);
        SecretsStorageInstance none = new SecretsStorageInstance(provider, StorageCategory.SECRET_STORE_LOCAL, StorageInstanceSpec.builder("empty").build());
        ConfigFactoryContext ctx = mock(ConfigFactoryContext.class);
        when(ctx.getSettings()).thenReturn(FactorySettings.of(Map.of()));
        when(ctx.getEvents()).thenReturn(events);
        none.init(ctx);
        none.postInit(mock(BootstrapConfigContext.class));
        assertEquals(1, unavailableEvents(), "not silently \"no source\" (F6)");
        }

    @Test
    void lookupOnlyBackendIsNeverEmpty()
        {
        backend.canList = false;
        ConfigLayerInterface layer = layerFor("db");
        assertFalse(layer.isEmpty(), "unknown, must be asked");
        assertNull(layer.tryToGetKeyIterator());
        backend.canList = true;
        assertTrue(layer.isEmpty(), "listing says: nothing for db");
        }

    @Test
    void anInstanceThatFailsToOpenReadsNothingAndIsReported() throws ConfigCheckedException
        {
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("broken");
        when(provider.open(any(), any())).thenThrow(new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE));
        SecretsStorageInstance broken = new SecretsStorageInstance(provider, StorageCategory.SECRET_STORE_LOCAL, StorageInstanceSpec.builder("broken").name("x").build());
        ConfigFactoryContext ctx = mock(ConfigFactoryContext.class);
        when(ctx.getSettings()).thenReturn(FactorySettings.of(Map.of()));
        when(ctx.getEvents()).thenReturn(events);
        broken.init(ctx);
        broken.postInit(mock(BootstrapConfigContext.class));
        assertEquals(1, unavailableEvents());
        assertEquals("broken:x", broken.getInstanceID());
        LayeredConfigurationInterface layered = mock(LayeredConfigurationInterface.class);
        broken.updateConfigurationLayers("db", ConfigStorageLocations.of(ConfigScope.USER, broken, null, null), layered);
        verifyNoInteractions(layered);
        }

    // ---- step 5.3: default locations ---------------------------------------------------------------------------

    /** an instance whose provider keeps the default defaultScope() (a mock would answer null otherwise). */
    private SecretsStorageInstance withCategory(StorageCategory category)
        {
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("cat");
        when(provider.defaultScope(any(), any())).thenCallRealMethod();
        SecretsStorageInstance i = new SecretsStorageInstance(provider, category, StorageInstanceSpec.builder("cat").build());
        ConfigFactoryContext ctx = mock(ConfigFactoryContext.class);
        when(ctx.getLogger()).thenReturn(logger);
        i.init(ctx);
        return i;
        }

    @Test
    void defaultLocationScopeFollowsTheCategory()
        {
        SecretsStorageInstance local = withCategory(StorageCategory.SECRET_STORE_LOCAL);
        List<ConfigStorageLocation> locations = local.getDefaultLocations();
        assertEquals(1, locations.size());
        assertEquals(ConfigScope.USER, locations.get(0).getScope());
        assertSame(local, locations.get(0).getStorage(), "the instance's own location");

        List<ConfigStorageLocation> shared = withCategory(StorageCategory.SECRET_STORE_SHARED).getDefaultLocations();
        assertEquals(1, shared.size());
        assertEquals(ConfigScope.CLOUD, shared.get(0).getScope());
        verify(logger, never()).warn(anyString());
        }

    @Test
    void anotherCategoryGivesNoDefaultLocationAndAWarning()
        {
        assertEquals(List.of(), withCategory(StorageCategory.DEPLOYMENT).getDefaultLocations());
        verify(logger, times(1)).warn(contains("category DEPLOYMENT"));
        }

    @Test
    void theProviderMayChooseTheScopePerInstance() throws ConfigCheckedException
        {
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("own");
        StorageInstanceSpec system = StorageInstanceSpec.builder("own").name("system").build();
        when(provider.defaultScope(eq(system), eq(StorageCategory.SECRET_STORE_LOCAL))).thenReturn(ConfigScope.HOST);
        SecretsStorageInstance i = new SecretsStorageInstance(provider, StorageCategory.SECRET_STORE_LOCAL, system);
        i.init(mock(ConfigFactoryContext.class));
        assertEquals(ConfigScope.HOST, i.getDefaultLocations().get(0).getScope());
        }

    @Test
    void aFailingDefaultScopeGivesNoLocationAndAWarningWithoutItsMessage()
        {
        ConfigSecretsProvider provider = mock(ConfigSecretsProvider.class);
        when(provider.getProviderID()).thenReturn("bad");
        when(provider.defaultScope(any(), any())).thenThrow(new IllegalStateException("token=hunter2"));
        SecretsStorageInstance i = new SecretsStorageInstance(provider, StorageCategory.SECRET_STORE_LOCAL, StorageInstanceSpec.builder("bad").build());
        ConfigFactoryContext ctx = mock(ConfigFactoryContext.class);
        when(ctx.getLogger()).thenReturn(logger);
        i.init(ctx);
        assertEquals(List.of(), i.getDefaultLocations());
        org.mockito.ArgumentCaptor<String> warned = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).warn(warned.capture());
        assertTrue(warned.getValue().contains("IllegalStateException"), warned.getValue());
        assertFalse(warned.getValue().contains("hunter2"), warned.getValue());
        }
}
//___EOF___
