package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SCHEMA_STRICT_MODE and replacing a schema (MLIB-198). Before 0.9.1 both settings had no effect: the schema read
 * them in init(), which nothing called. Strict mode is now applied by the configuration, for every kind of schema;
 * replacing a schema always replaces its defaults.
 * <p>
 * Realistic input: a .properties file in a test directory holding a declared and an undeclared key, a schema in the
 * plain array form.
 */
class SchemaStrictModeTest
{
    private static final String SCHEMA = "[{\"KEY\":\"declared\",\"TYPE\":\"NUMBER\",\"DEFAULT\":\"7\"}]";
    private Path dir;

    @BeforeEach
    void setUp() throws IOException
        {
        dir = Files.createTempDirectory("mconfig-strict");
        Files.write(dir.resolve("strict.properties"), List.of("declared=1", "undeclared=2"), StandardCharsets.UTF_8);
        Files.write(dir.resolve("loose.properties"), List.of("anything=3"), StandardCharsets.UTF_8);
        }

    @AfterEach
    void tearDown() throws IOException
        {
        try (Stream<Path> walk = Files.walk(dir))
            { walk.sorted(Comparator.reverseOrder()).forEach(p->p.toFile().delete()); }
        }

    private ConfigFactory factory(boolean strict) throws Exception
        {
        ConfigFactoryBuilder builder = ConfigFactoryBuilder.create("metabit", "STRICT-TEST");
        builder.setTestMode(true);
        builder.setTestConfigPaths(ConfigScope.USER, List.of(dir.toString()));
        builder.setFeature(ConfigFeature.SCHEMA_STRICT_MODE, strict);
        ConfigFactory factory = builder.build();
        factory.addConfigSchema("strict", SCHEMA);
        return factory;
        }

    @Test
    void strictModeRejectsUndeclaredKeysOnReadAndWrite() throws Exception
        {
        try (ConfigFactory factory = factory(true))
            {
            Configuration cfg = factory.getConfig("strict");
            assertEquals(1, cfg.getInteger("declared"), "declared keys read as usual");
            ConfigException thrown = assertThrows(ConfigException.class, ()->cfg.getString("undeclared"));
            assertEquals(ConfigException.ConfigExceptionReason.INVALID_VALUE, thrown.getReason(), thrown.getMessage());
            assertTrue(cfg.validate().stream().anyMatch(e->e.getKind() == ConfigEvent.Kind.VALUE_REJECTED && "undeclared".equals(e.getKeyPath())),
                    "validate() reports the undeclared key");

            ConfigException refused = assertThrows(ConfigException.class, ()->cfg.put("other", "x", ConfigScope.USER));
            assertInstanceOf(ConfigCheckedException.class, refused.getCause(), "as for any value the schema refuses");
            assertEquals(ConfigCheckedException.ConfigExceptionReason.INPUT_INVALID, ((ConfigCheckedException) refused.getCause()).getReason());
            assertFalse(Files.readString(dir.resolve("strict.properties")).contains("other"), "nothing was written");

            assertEquals("3", factory.getConfig("loose").getString("anything"), "a configuration without schema is not affected");
            }
        }

    @Test
    void withoutStrictModeUndeclaredKeysPass() throws Exception
        {
        try (ConfigFactory factory = factory(false))
            {
            Configuration cfg = factory.getConfig("strict");
            assertEquals("2", cfg.getString("undeclared"));
            assertNotNull(cfg.put("other", "x", ConfigScope.USER));
            assertEquals("x", cfg.getString("other"));
            }
        }

    @Test
    void replacingASchemaReplacesItsDefaults() throws Exception
        {
        Files.delete(dir.resolve("strict.properties"));
        try (ConfigFactory factory = factory(false))
            {
            factory.addConfigSchema("other", "[{\"KEY\":\"fresh\",\"TYPE\":\"NUMBER\",\"DEFAULT\":\"8\"}]");
            Configuration cfg = factory.getConfig("strict");
            assertEquals(7, cfg.getInteger("declared"), "the first schema's default");

            cfg.setConfigSchema(factory.getConfig("other").getConfigSchema());
            assertEquals(8, cfg.getInteger("fresh"), "the new schema's default");
            assertThrows(ConfigException.class, ()->cfg.getInteger("declared"), "the replaced schema's default is gone");

            cfg.setConfigSchema(null);
            assertThrows(ConfigException.class, ()->cfg.getInteger("fresh"), "a removed schema takes its defaults along");
            }
        }
}
//___EOF___
