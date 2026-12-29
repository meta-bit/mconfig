package org.metabit.platform.support.config.source.mounted;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-204: secret directories the application declares (Docker/Compose and Podman {@code /run/secrets}, systemd
 * {@code $CREDENTIALS_DIRECTORY}), read by the storage declared-secrets, without any Kubernetes module. Realistic
 * input: the file names these platforms produce.
 */
class DeclaredSecretDirectoriesStorageTest
{
    private static final String STORAGE_ID = "declared-secrets";

    private static ConfigFactoryBuilder builder(Map<String, String> env, String... entries) throws ConfigCheckedException
        {
        return ConfigFactoryBuilder.create("ACME", "secretDirApp")
                .setTestMode(true)
                .setTestEnvironment(env)
                .setFeature(MountedSecretsFeatures.DIRECTORIES, Arrays.asList(entries));
        }

    private static ConfigFactoryBuilder builder(String... entries) throws ConfigCheckedException
        {
        return builder(Collections.emptyMap(), entries);
        }

    private static void write(Path file, String content) throws Exception
        {
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        }

    private static long count(List<ConfigEvent> events, String detailCode)
        {
        return events.stream().filter(e->detailCode.equals(e.getDetailCode())).count();
        }

    private static String path(Path p)
        {
        return p.toAbsolutePath().toString();
        }

    @Test
    void perConfigLayoutGivesSecretEntriesInSession(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("app-secrets");
        write(secrets.resolve("admin/password"), "s3cret\n");
        write(secrets.resolve("admin/db/password"), "nested");

        try (ConfigFactory factory = builder(path(secrets)).build())
            {
            Configuration cfg = factory.getConfig("admin");
            assertEquals("s3cret", cfg.getString("password"), "trailing line end dropped in the text view");
            assertEquals("nested", cfg.getString("db/password"));
            ConfigEntry entry = cfg.getConfigEntryFromFullKey("password", null);
            assertTrue(entry.isSecret(), "secret by source, no schema involved");
            assertEquals(ConfigScope.SESSION, entry.getScope());
            assertTrue(entry.getLocation().toLocationString().contains(STORAGE_ID), entry.getLocation().toLocationString());
            assertFalse(entry.toString().contains("s3cret"), "redacted in toString()");
            SecretValue secret = cfg.getSecret("password");
            assertNotNull(secret);
            assertEquals("s3cret\n", new String(secret.getValue(), StandardCharsets.UTF_8), "bytes unchanged");
            secret.erase();
            }
        }

    /** Docker/Compose and Podman: /run/secrets/<name>, flat; two configurations told apart by a prefix. */
    @Test
    void flatDirectoryWithPrefixesSplitsIntoConfigurations(@TempDir Path tmp) throws Exception
        {
        Path run = tmp.resolve("run-secrets");
        write(run.resolve("admin_password"), "adminpw\n");
        write(run.resolve("admin_user"), "root");
        write(run.resolve("db_password"), "dbpw");
        write(run.resolve("admin_"), "no key: the name is just the prefix");
        write(run.resolve("unrelated"), "x");

        try (ConfigFactory factory = builder("admin="+path(run.resolve("admin_*")), "db="+path(run.resolve("db_*"))).build())
            {
            Configuration admin = factory.getConfig("admin");
            assertEquals("adminpw", admin.getString("password"), "prefix removed from the key");
            assertEquals("root", admin.getString("user"));
            assertNull(admin.getConfigEntryFromFullKey("db_password", null), "another configuration's file");
            assertNull(admin.getConfigEntryFromFullKey("unrelated", null));
            assertNull(admin.getConfigEntryFromFullKey("", null));
            ConfigEntry entry = admin.getConfigEntryFromFullKey("password", null);
            assertTrue(entry.isSecret());
            String where = entry.getLocation().toLocationString();
            assertTrue(where.contains(STORAGE_ID) && where.contains("admin_*") && where.contains("(config admin)"), where);
            assertEquals(run.resolve("admin_password").toUri(), entry.getURI(), "the URI names the file");

            Configuration db = factory.getConfig("db");
            assertEquals("dbpw", db.getString("password"));
            assertNull(db.getConfigEntryFromFullKey("user", null));

            Configuration other = factory.getConfig("unrelated");
            assertNull(other.getConfigEntryFromFullKey("unrelated", null), "a flat directory serves only its bound configuration");
            }
        }

    /** systemd: $CREDENTIALS_DIRECTORY holds the credentials of one unit; without a prefix all files belong to the configuration. */
    @Test
    void flatDirectoryWithoutPrefixBelongsWhollyToTheConfiguration(@TempDir Path tmp) throws Exception
        {
        Path creds = tmp.resolve("credentials").resolve("app.service");
        write(creds.resolve("password"), "pw");
        write(creds.resolve("token"), "tk");

        try (ConfigFactory factory = builder("HOST:admin="+path(creds)).build())
            {
            Configuration cfg = factory.getConfig("admin");
            assertEquals("pw", cfg.getString("password"));
            assertEquals("tk", cfg.getString("token"));
            assertEquals(ConfigScope.HOST, cfg.getConfigEntryFromFullKey("token", null).getScope(), "the entry's scope prefix");
            assertNull(factory.getConfig("password").getConfigEntryFromFullKey("password", null), "not read per configuration");
            }
        }

    /** acceptance: hides a HOST .properties value of the same key and outranks an environment variable (SESSION). */
    @Test
    void ranksAboveHostFileAndEnvironmentVariable(@TempDir Path tmp) throws Exception
        {
        Path host = tmp.resolve("host");
        write(host.resolve("admin.properties"), "password=fromHostFile\nuser=fromHostFile\nport=8080\n");
        Path run = tmp.resolve("run-secrets");
        write(run.resolve("admin_password"), "fromSecret\n");
        write(run.resolve("admin_user"), "fromSecret");
        Map<String, String> env = new HashMap<>();
        env.put("SECRETDIRAPP_ADMIN_PASSWORD", "fromEnv");
        env.put("SECRETDIRAPP_ADMIN_PORT", "9090");

        try (ConfigFactory factory = builder(env, "admin="+path(run.resolve("admin_*")))
                .setFeature(ConfigFeature.TESTMODE_DIRECTORIES, Collections.singletonList("HOST:"+path(host)))
                .build())
            {
            Configuration cfg = factory.getConfig("admin");
            assertEquals("fromSecret", cfg.getString("password"), "secret store above an environment variable, same scope");
            assertEquals("fromSecret", cfg.getString("user"), "SESSION above HOST");
            assertEquals(9090, cfg.getInteger("port"), "other keys unaffected: environment above HOST");
            assertTrue(cfg.getConfigEntryFromFullKey("password", null).isSecret());
            }
        }

    /** acceptance: a declared but missing directory gives WARNING + SOURCE_UNAVAILABLE; the rest still works. */
    @Test
    void missingDeclaredDirectoryIsReported(@TempDir Path tmp) throws Exception
        {
        Path present = tmp.resolve("present");
        write(present.resolve("admin/password"), "pw");
        Path missing = tmp.resolve("missing");
        try (ConfigFactory factory = builder(path(missing), "db="+path(tmp.resolve("gone").resolve("db_*")), path(present)).build())
            {
            List<ConfigEvent> events = factory.getEvents();
            assertEquals(2, count(events, "MOUNTED_SECRETS_DIRECTORY_MISSING"), events.toString());
            for (ConfigEvent e : events)
                {
                if ("MOUNTED_SECRETS_DIRECTORY_MISSING".equals(e.getDetailCode()))
                    {
                    assertEquals(ConfigEvent.Kind.SOURCE_UNAVAILABLE, e.getKind());
                    assertEquals(ConfigEvent.Severity.WARNING, e.getSeverity());
                    }
                }
            assertEquals("pw", factory.getConfig("admin").getString("password"));
            }
        }

    @Test
    void refusedEntriesAreNotRead(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("s");
        write(secrets.resolve("admin/password"), "pw");
        Path dotted = secrets.resolve("..").resolve("s");
        try (ConfigFactory factory = builder(path(dotted), "relative/dir").build())
            {
            assertNull(factory.getConfig("admin").getConfigEntryFromFullKey("password", null), "'..' and relative entries refused");
            }
        }

    /**
     * acceptance: a rotated file is seen at the next change check. As a Compose bind mount of a single file pins the
     * inode, rotation is an in-place write (D8). A change to another configuration's file causes no reload.
     */
    @Test
    void inPlaceRewriteIsSeenAtTheNextChangeCheck(@TempDir Path tmp) throws Exception
        {
        Path run = tmp.resolve("run-secrets");
        Path file = run.resolve("admin_password");
        write(file, "first\n");
        write(run.resolve("db_password"), "db1");
        try (ConfigFactory factory = builder("admin="+path(run.resolve("admin_*"))).setFeature(ConfigFeature.UPDATE_CHECK_FREQUENCY_MS, 100).build())
            {
            Configuration cfg = factory.getConfig("admin");
            List<String> told = Collections.synchronizedList(new ArrayList<>());
            cfg.subscribeToUpdates("password", loc->told.add(cfg.getString("password")));
            assertEquals("first", cfg.getString("password"));

            write(run.resolve("db_password"), "db2-longer");
            Thread.sleep(600);
            assertTrue(told.isEmpty(), "another configuration's file changed: no reload, nothing told");

            write(file, "second-value\n"); // in place: same inode, other size
            String seen = cfg.getString("password");
            long deadline = System.currentTimeMillis()+10_000;
            while (!"second-value".equals(seen) && (System.currentTimeMillis() < deadline))
                {
                Thread.sleep(50);
                seen = cfg.getString("password");
                }
            assertEquals("second-value", seen, "the rewritten value arrives");
            assertTrue(cfg.getConfigEntryFromFullKey("password", null).isSecret());
            }
        }

    /** D2: a POLICY: entry follows the directory rule; build() fails in productive mode without the code-only opt-in. */
    @Test
    void policyEntryRefusedAtBuildInProductiveMode()
        {
        String entry = "POLICY:/nonexistent/mconfig-declared-secrets-policy-test";
        ConfigFactoryBuilder refused = ConfigFactoryBuilder.create("metabit", "DECLARED_SECRETS_POLICY_TEST")
                .setFeature(MountedSecretsFeatures.DIRECTORIES, List.of(entry));
        ConfigException e = assertThrows(ConfigException.class, refused::build);
        assertEquals(ConfigException.ConfigExceptionReason.ARGUMENT_REFUSED, e.getReason());
        ConfigFactoryBuilder optIn = ConfigFactoryBuilder.create("metabit", "DECLARED_SECRETS_POLICY_TEST")
                .setFeature(MountedSecretsFeatures.DIRECTORIES, List.of(entry))
                .setFeature(ConfigFeature.ALLOW_APPLICATION_POLICY_LOCATIONS, true);
        assertDoesNotThrow(()->optIn.build().close());
        }

    /** D3 (a): from outside the process only as a runtime setting the application delegates in code. */
    @Test
    void runtimeSettingAppliesOnlyWhenDelegated(@TempDir Path tmp) throws Exception
        {
        Path secrets = tmp.resolve("s");
        write(secrets.resolve("admin/password"), "pw");
        String property = "mconfig.runtime.mounted.secrets.directories";
        System.setProperty(property, path(secrets));
        try
            {
            try (ConfigFactory notDelegated = ConfigFactoryBuilder.create("ACME", "secretDirApp").setTestMode(true).build())
                {
                assertNull(notDelegated.getConfig("admin").getConfigEntryFromFullKey("password", null), "not delegated: not read");
                }
            try (ConfigFactory delegated = ConfigFactoryBuilder.create("ACME", "secretDirApp").setTestMode(true)
                    .setFeature(ConfigFeature.ALLOW_MCONFIG_RUNTIME_SETTINGS, true).build())
                {
                ConfigEntry entry = delegated.getConfig("admin").getConfigEntryFromFullKey("password", null);
                assertNotNull(entry, "delegated: read");
                assertTrue(entry.isSecret());
                }
            }
        finally
            {
            System.clearProperty(property);
            }
        }

    @Test
    void withoutTheSettingNothingIsRead(@TempDir Path tmp) throws Exception
        {
        try (ConfigFactory factory = ConfigFactoryBuilder.create("ACME", "secretDirApp").setTestMode(true).build())
            {
            assertEquals(0, count(factory.getEvents(), "MOUNTED_SECRETS_DIRECTORY_MISSING"));
            }
        }
}
//___EOF___
