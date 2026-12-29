package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.SecretType;
import org.metabit.platform.support.config.interfaces.SecretValue;
import org.metabit.platform.support.config.spi.BasicSecretValue;
import org.metabit.platform.support.config.spi.SecretRedaction;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a {@link SecretValue} written with {@code put()} (since 0.9.2): the entry is secret by its source, with or without a
 * schema; the configuration holds its own copy, so neither the writer's nor a reader's {@code erase()} touches what is
 * stored; output paths redact it; the secret type is kept. Realistic input: a database password and an RSA private key
 * (DER bytes), written at RUNTIME and to a file location.
 */
class SecretValuePutTest
{
    private static final byte[] PASSWORD = "s3cr3t-päss".getBytes(StandardCharsets.UTF_8);

    @TempDir Path dir;

    private static SecretValue password()
        { return new BasicSecretValue(PASSWORD, SecretType.PLAIN_TEXT); }

    private static byte[] privateKeyDer() throws Exception
        {
        java.security.KeyPairGenerator kpg = java.security.KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        return kpg.generateKeyPair().getPrivate().getEncoded();
        }

    private ConfigFactory factory() throws Exception
        {
        return ConfigFactoryBuilder.create("metabit", "SECRET-PUT-TEST")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()))
                .build();
        }

    @Test
    void withoutSchemaTheEntryIsSecretAndOwnsItsCopy() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration db = factory.getConfig("db");
            SecretValue written = password();
            ConfigWriteResult result = db.put("password", written, ConfigScope.RUNTIME);
            assertEquals(ConfigScope.RUNTIME, result.getScope());
            written.erase(); // the writer erases its object right after put(), as the docs advise

            SecretValue first = db.getSecret("password");
            assertArrayEquals(PASSWORD, first.getValue(), "the writer's erase() leaves the stored value intact");
            assertEquals(SecretType.PLAIN_TEXT, first.getType(), "the secret type is kept");
            first.erase();
            assertArrayEquals(PASSWORD, db.getSecret("password").getValue(), "a reader's erase() leaves it intact too");

            ConfigEntry entry = db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class));
            assertTrue(entry.isSecret(), "secret by source, no schema");
            assertTrue(SecretRedaction.isConfidential(entry), "output paths (CLI, exports) redact it");
            assertFalse(entry.toString().contains("s3cr3t"), entry.toString());
            assertFalse(entry.toString().contains("BasicSecretValue@"), entry.toString());
            // getString() is an explicit single-value request: the text, not the object's identity
            assertEquals("s3cr3t-päss", db.getString("password"));
            }
        }

    @Test
    void scopeSetVariantWritesToTheHighestScope() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration db = factory.getConfig("db");
            ConfigWriteResult result = db.put("password", password(), EnumSet.of(ConfigScope.RUNTIME, ConfigScope.SESSION));
            assertEquals(ConfigScope.RUNTIME, result.getScope());
            assertArrayEquals(PASSWORD, db.getSecret("password").getValue());
            }
        }

    @Test
    void withSecretSchemaTheWritersEraseLeavesTheStoredValue() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            factory.addConfigSchema("db", "[{\"KEY\":\"password\",\"TYPE\":\"STRING\",\"SECRET\":true}]");
            Configuration db = factory.getConfig("db");
            SecretValue written = password();
            db.put("password", written, ConfigScope.RUNTIME);
            written.erase(); // before 0.9.2 the entry held this very object, so this wiped the stored secret
            assertArrayEquals(PASSWORD, db.getSecret("password").getValue());
            }
        }

    @Test
    void binarySecretKeepsBytesAndType() throws Exception
        {
        byte[] der = privateKeyDer();
        try (ConfigFactory factory = factory())
            {
            Configuration keys = factory.getConfig("keys");
            keys.put("rsa/private", new BasicSecretValue(der, SecretType.PRIVATE_KEY), ConfigScope.RUNTIME);
            SecretValue read = keys.getSecret("rsa/private");
            assertArrayEquals(der, read.getValue());
            assertEquals(SecretType.PRIVATE_KEY, read.getType());
            assertEquals(ConfigEntryType.BYTES, keys.getConfigEntryFromFullKey("rsa/private", EnumSet.allOf(ConfigScope.class)).getType());
            }
        }

    /** a later plain write replaces the secret; a later secret write replaces a plain value */
    @Test
    void replacingInBothDirections() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration db = factory.getConfig("db");
            db.put("password", "plain", ConfigScope.RUNTIME);
            db.put("password", password(), ConfigScope.RUNTIME);
            assertTrue(db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class)).isSecret());
            assertArrayEquals(PASSWORD, db.getSecret("password").getValue());
            }
        }

    /**
     * written to a file location with a schema marking the key secret: the file holds the value (the secret stays
     * intact in its own storage), and a new factory reads it back as a secret.
     * <p>
     * Text secrets only: binary values (BYTES) are written to text formats as UTF-8 text, which garbles bytes that are
     * not valid UTF-8, secret or not; known, not part of this change.
     */
    @Test
    void fileRoundTripWithSecretSchema() throws Exception
        {
        String schema = "[{\"KEY\":\"db/password\",\"TYPE\":\"STRING\",\"SECRET\":true}]";
        Files.write(dir.resolve("crypto.properties"), "# keys\n".getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = factory())
            {
            factory.addConfigSchema("crypto", schema);
            Configuration crypto = factory.getConfig("crypto");
            SecretValue written = password();
            assertEquals(ConfigScope.USER, crypto.put("db/password", written, ConfigScope.USER).getScope());
            written.erase();
            assertArrayEquals(PASSWORD, crypto.getSecret("db/password").getValue(), "read in the same factory");
            }
        String file = new String(Files.readAllBytes(dir.resolve("crypto.properties")), StandardCharsets.UTF_8);
        assertTrue(file.contains("s3cr3t"), "the secret stays intact in its own storage: "+file);
        assertFalse(file.contains(SecretRedaction.REDACTED), file);
        assertFalse(file.contains("BasicSecretValue@"), file);
        try (ConfigFactory factory = factory())
            {
            factory.addConfigSchema("crypto", schema);
            Configuration crypto = factory.getConfig("crypto");
            assertArrayEquals(PASSWORD, crypto.getSecret("db/password").getValue());
            assertTrue(crypto.getConfigEntryFromFullKey("db/password", EnumSet.allOf(ConfigScope.class)).isSecret());
            }
        }

    /**
     * without a schema, a file keeps no mark: the value is secret while this configuration holds it, and a new factory
     * reads the file's text as a plain value. To keep it secret on reading back, the schema marks the key SECRET.
     */
    @Test
    void fileWithoutSchemaKeepsNoMark() throws Exception
        {
        Files.write(dir.resolve("plain.properties"), "# no schema\n".getBytes(StandardCharsets.UTF_8));
        try (ConfigFactory factory = factory())
            {
            Configuration plain = factory.getConfig("plain");
            plain.put("password", password(), ConfigScope.USER);
            }
        try (ConfigFactory factory = factory())
            {
            Configuration plain = factory.getConfig("plain");
            assertEquals("s3cr3t-päss", plain.getString("password"));
            assertFalse(plain.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class)).isSecret());
            }
        }

    /**
     * the schema's checks still apply, as for a SECRET entry: PATTERN against the text; a NUMBER key refuses a secret
     * value, even one that reads as a number, as it refuses an Integer when the key is marked SECRET (a secret entry
     * gives out no number to check). Pinned, to notice when this changes.
     */
    @Test
    void schemaChecksApplyToSecretValues() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            factory.addConfigSchema("app", "[{\"KEY\":\"pin\",\"TYPE\":\"STRING\",\"PATTERN\":\"[0-9]{4}\"},"
                    +"{\"KEY\":\"port\",\"TYPE\":\"NUMBER\"},{\"KEY\":\"secretport\",\"TYPE\":\"NUMBER\",\"SECRET\":true}]");
            Configuration app = factory.getConfig("app");
            StringBuilder outcome = new StringBuilder();
            outcome.append("pin ok: ").append(attempt(app, "pin", "1234"));
            outcome.append("; pin bad: ").append(attempt(app, "pin", "12ab"));
            outcome.append("; port number: ").append(attempt(app, "port", "8080"));
            outcome.append("; port text: ").append(attempt(app, "port", "abc"));
            String plainToSecretNumber;
            try
                { app.put("secretport", 8080, ConfigScope.RUNTIME); plainToSecretNumber = "written"; }
            catch (ConfigException e)
                { plainToSecretNumber = "refused "+reasonOf(e); }
            outcome.append("; Integer to a SECRET NUMBER key: ").append(plainToSecretNumber);
            assertEquals(EXPECTED_SCHEMA_OUTCOME, outcome.toString());
            }
        }

    private static final String EXPECTED_SCHEMA_OUTCOME = "pin ok: written, secret=true, type=STRING; pin bad: refused INPUT_INVALID; "
            +"port number: refused INPUT_INVALID; port text: refused INPUT_INVALID; Integer to a SECRET NUMBER key: refused INPUT_INVALID";

    private static String attempt(Configuration cfg, String key, String text)
        {
        try
            {
            cfg.put(key, new BasicSecretValue(text.getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT), ConfigScope.RUNTIME);
            ConfigEntry entry = cfg.getConfigEntryFromFullKey(key, EnumSet.allOf(ConfigScope.class));
            return "written, secret="+entry.isSecret()+", type="+entry.getType();
            }
        catch (ConfigException e)
            { return "refused "+reasonOf(e); }
        }

    private static String reasonOf(ConfigException e)
        {
        return (e.getCause() instanceof ConfigCheckedException) ? String.valueOf(((ConfigCheckedException) e.getCause()).getReason()) : String.valueOf(e.getReason());
        }

    @Test
    void cursorPutAndSetValueKeepTheSecret() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration db = factory.getConfig("db");
            ConfigCursor cursor = db.getConfigCursor();
            cursor.put("password", password(), ConfigScope.RUNTIME); // before 0.9.2: stored as "…BasicSecretValue@1a2b"
            assertArrayEquals(PASSWORD, db.getSecret("password").getValue());
            assertTrue(db.getConfigEntryFromFullKey("password", EnumSet.allOf(ConfigScope.class)).isSecret());

            db.put("token", "plain-token", ConfigScope.RUNTIME);
            ConfigCursor c2 = db.getConfigCursor();
            assertTrue(c2.moveTo("token"), "cursor finds the plain entry");
            SecretValue token = new BasicSecretValue("t0ken".getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
            c2.setValue(token);
            token.erase();
            ConfigEntry entry = db.getConfigEntryFromFullKey("token", EnumSet.allOf(ConfigScope.class));
            assertTrue(entry.isSecret(), "setValue(SecretValue) makes the entry secret");
            SecretValue first = db.getSecret("token");
            assertArrayEquals("t0ken".getBytes(StandardCharsets.UTF_8), first.getValue());
            first.erase();
            assertArrayEquals("t0ken".getBytes(StandardCharsets.UTF_8), db.getSecret("token").getValue(), "readers get copies");

            // setValue on an entry that is secret already: the new value is copied as well
            ConfigCursor c3 = db.getConfigCursor();
            assertTrue(c3.moveTo("password"));
            SecretValue changed = new BasicSecretValue("ch4nged".getBytes(StandardCharsets.UTF_8), SecretType.PLAIN_TEXT);
            c3.setValue(changed);
            changed.erase();
            assertArrayEquals("ch4nged".getBytes(StandardCharsets.UTF_8), db.getSecret("password").getValue());
            }
        }
}
//___EOF___
