package org.metabit.testing.platform.support.config.test.secrets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.spi.BasicSecretValue;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a secret access of another module, through the real secrets adapter of mConfigSecrets, in a real factory, as an
 * application gets it with mconfigbasicbinary (MLIB-152, MLIB-170 step 5.2). The fake module is registered through
 * META-INF/services in this module's test resources.
 */
class SecretAccessEndToEndTest
{
    static final String ID = "fake-store";
    /** a binary key: not valid UTF-8 */
    static final byte[] KEY_BYTES = {(byte) 0x30, (byte) 0x82, (byte) 0xC3, (byte) 0x28, (byte) 0xFF, (byte) 0x00, (byte) 0xA0};
    static final List<String> CLOSED = Collections.synchronizedList(new ArrayList<>());
    static volatile List<StorageInstanceSpec> DEFAULTS = List.of();

    /** the module: one secret access. */
    public static final class FakeSecretsModule implements ConfigModuleInterface
    {
        @Override
        public ConfigModuleDescriptor describe()
            {
            return ConfigModuleDescriptor.builder("fake-secrets-it")
                    .secretAccess(ID, StorageCategory.SECRET_STORE_LOCAL, FakeAccess::new)
                    .build();
            }
    }

    /** a backend with one secret set per account: <account>-<configuration>-<key>. */
    static final class FakeAccess implements ConfigSecretAccess
    {
        @Override public String getAccessID() { return ID; }
        @Override public boolean test(FactorySettings settings, ConfigLoggingInterface logger) { return true; }
        @Override public List<StorageInstanceSpec> defaultInstances(BootstrapConfigContext bootstrapCtx) { return DEFAULTS; }

        @Override
        public ConfigSecretAccessInstance open(StorageInstanceSpec spec, BootstrapConfigContext bootstrapCtx)
            {
            String account = String.valueOf(spec.getParameter("account"));
            return new ConfigSecretAccessInstance()
                {
                @Override public String getInstanceID() { return ID+"@"+account; }

                @Override
                public SecretValue lookup(String configName, String key)
                    {
                    if ("tlskey".equals(key))
                        { return new BasicSecretValue(KEY_BYTES.clone(), SecretType.PRIVATE_KEY); }
                    if ("b64key".equals(key))
                        { return new BasicSecretValue("AAEC/w==".getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT); } // a key as Base64 text, as stores keep it
                    if (!"password".equals(key))
                        { return null; }
                    return new BasicSecretValue((account+"-"+configName+"-"+key).getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
                    }

                @Override public void close() { CLOSED.add(getInstanceID()); }
                };
            }
    }

    private static SourceSpec account(String name, ConfigScope scope)
        { return SourceSpec.of(scope, StorageInstanceSpec.builder(ID).parameter("account", name).build(), null); }

    @BeforeEach
    void clear()
        {
        CLOSED.clear();
        DEFAULTS = List.of();
        }

    /** step 5.3: a default instance gets one location, its scope from the category (SECRET_STORE_LOCAL: USER). */
    @Test
    void aDefaultInstanceIsReadAtTheScopeOfItsCategory() throws Exception
        {
        DEFAULTS = List.of(StorageInstanceSpec.builder(ID).parameter("account", "login").build());
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "SECRETS-E2E");
        builder.setTestMode(true);
        builder.addSource(account("bob", ConfigScope.ORGANIZATION));
        try (ConfigFactory factory = builder.build())
            {
            Configuration db = factory.getConfig("db");
            assertEquals("login-db-password", new String(db.getSecret("password").getValue(), StandardCharsets.UTF_8),
                    "the default instance (USER) ranks above the added one (ORGANIZATION)");
            ConfigEntry entry = db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class));
            assertEquals(ConfigScope.USER, entry.getScope());
            assertTrue(entry.getLocation().toLocationString().contains("fake-store@login"), entry.getLocation().toString());
            List<ConfigEntry> trace = db.getEntryTrace("password", EnumSet.allOf(ConfigScope.class));
            assertEquals(1, trace.stream().filter(e->e.getLocation().toLocationString().contains("fake-store@login")).count(),
                    "one default location, not more");
            }
        assertEquals(Set.of("fake-store@login", "fake-store@bob"), new HashSet<>(CLOSED));
        }

    @Test
    void secretsComeThroughTheAdapterPerConfigurationAndInstance() throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "SECRETS-E2E");
        builder.setTestMode(true);
        builder.addSource(account("alice", ConfigScope.USER));
        builder.addSource(account("bob", ConfigScope.ORGANIZATION));
        try (ConfigFactory factory = builder.build())
            {
            Configuration db = factory.getConfig("db");
            SecretValue secret = db.getSecret("password");
            assertNotNull(secret, "the provider's secret is found");
            assertEquals("alice-db-password", new String(secret.getValue(), StandardCharsets.UTF_8), "USER (alice) ranks above ORGANIZATION (bob)");
            assertEquals("alice-mail-password", new String(factory.getConfig("mail").getSecret("password").getValue(), StandardCharsets.UTF_8),
                    "lookups are per configuration (F1)");

            ConfigEntry entry = db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class));
            assertTrue(entry.isSecret());
            assertFalse(entry.toString().contains("alice-db-password"), entry.toString());
            assertTrue(entry.getLocation().toLocationString().contains("fake-store@alice"), "the location names provider and instance (F4): "+entry.getLocation());

            List<ConfigEntry> trace = db.getEntryTrace("password", EnumSet.allOf(ConfigScope.class));
            assertTrue(trace.stream().anyMatch(e->e.getLocation().toLocationString().contains("fake-store@bob")), "two specs, two instances (F3)");
            }
        assertEquals(Set.of("fake-store@alice", "fake-store@bob"), new HashSet<>(CLOSED), "closed with the factory (F5)");
        }

    /**
     * a schema covering a secret's key keeps it a secret entry (MLIB-198): getSecret() gives the source's value with its
     * type, not a PLAIN_TEXT copy made through a String. Before 0.9.1 the schema wrapper hid the secret entry, also
     * with "SECRET": true, the recommended setup.
     */
    @Test
    void aSchemaKeepsTheSourcesSecretValue() throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "SECRETS-E2E");
        builder.setTestMode(true);
        builder.addSource(account("alice", ConfigScope.USER));
        try (ConfigFactory factory = builder.build())
            {
            factory.addConfigSchema("db", "[{\"KEY\":\"password\",\"TYPE\":\"STRING\",\"SECRET\":true},"
                    +"{\"KEY\":\"tlskey\",\"TYPE\":\"BYTES\",\"SECRET\":true},"
                    +"{\"KEY\":\"b64key\",\"TYPE\":\"BYTES\",\"SECRET\":true}]");
            Configuration db = factory.getConfig("db");

            ConfigEntry entry = db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class));
            assertInstanceOf(org.metabit.platform.support.config.spi.SecretConfigEntry.class, entry, "still a secret entry under a schema");
            assertEquals(ConfigEntryType.STRING, entry.getType(), "the schema's view stays");
            assertFalse(entry.toString().contains("alice-db-password"), entry.toString());
            assertEquals("alice-db-password", new String(db.getSecret("password").getValue(), StandardCharsets.UTF_8));

            SecretValue key = db.getSecret("tlskey");
            assertEquals(SecretType.PRIVATE_KEY, key.getType(), "the source's secret type");
            assertArrayEquals(KEY_BYTES, key.getValue());

            SecretValue decoded = db.getSecret("b64key");
            assertArrayEquals(new byte[]{0, 1, 2, (byte) 0xFF}, decoded.getValue(), "BYTES over Base64 text: the bytes it stands for");
            assertEquals(SecretType.PLAIN_TEXT, decoded.getType(), "with the source's secret type");
            }
        }
}
//___EOF___
