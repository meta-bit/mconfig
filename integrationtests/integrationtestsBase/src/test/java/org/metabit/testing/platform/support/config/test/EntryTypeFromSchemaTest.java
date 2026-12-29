package org.metabit.testing.platform.support.config.test;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * since 0.9.1: an entry reports the type its schema declares ({@link ConfigEntry#getType()}), the stored type stays
 * available ({@link ConfigEntry#getStoredType()}, 0.9.1: {@code getStorageType()}), and schema defaults are typed when
 * loaded.
 * Realistic input: a .properties file (every value a STRING) and the schema
 * {@code .config/metabit/entryTypeTest/types.mconfig-schema.json} on the class path.
 */
class EntryTypeFromSchemaTest
{
    private static final byte[] BYTES = {0, 1, 2, (byte) 0xff}; // "AAEC/w==" in Base64
    private static final EnumSet<ConfigScope> ALL = EnumSet.allOf(ConfigScope.class);

    private Path userDir;

    @BeforeEach
    void setUp() throws IOException
        {
        userDir = Files.createTempDirectory("mconfig-entrytype");
        }

    @AfterEach
    void tearDown() throws IOException
        {
        try (Stream<Path> paths = Files.walk(userDir))
            { paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete); }
        }

    private ConfigFactory factory(String... lines) throws IOException, ConfigCheckedException
        {
        Files.write(userDir.resolve("types.properties"), Arrays.asList(lines), StandardCharsets.UTF_8);
        return ConfigFactoryBuilder.create("metabit", "entryTypeTest")
                .setTestMode(true)
                .setTestConfigPaths(ConfigScope.USER, List.of(userDir.toAbsolutePath().toString()))
                .setFeature(ConfigFeature.EXCEPTION_ON_MISSING_ENTRY, false)
                .build();
        }

    @SuppressWarnings("deprecation")
    private static ConfigEntryType deprecatedName(ConfigEntry entry)
        {
        return entry.getStorageType();
        }

    /** an entry written for 0.9.1 overrides only getStorageType(); getStoredType() asks it */
    @Test
    void implementationWithTheOldNameStillAnswers()
        {
        ConfigEntry old = new org.metabit.platform.support.config.spi.GenericConfigEntryLeaf("k", "a,b", ConfigEntryType.STRING,
                new org.metabit.platform.support.config.spi.ConfigEntryMetadata((org.metabit.platform.support.config.interfaces.ConfigStorageLocation) null))
            {
            @SuppressWarnings("deprecation")
            @Override
            public ConfigEntryType getStorageType() { return ConfigEntryType.MULTIPLE_STRINGS; }
            };
        assertEquals(ConfigEntryType.MULTIPLE_STRINGS, old.getStoredType());
        }

    @Test
    void valuesFromAPropertiesFileReportTheSchemaType() throws Exception
        {
        try (ConfigFactory factory = factory("flag=true", "count=7", "variant=modern"))
            {
            Configuration config = factory.getConfig("types");
            ConfigEntry flag = config.getConfigEntryFromFullKey("flag", ALL);
            assertEquals(ConfigEntryType.BOOLEAN, flag.getType());
            assertEquals(ConfigEntryType.STRING, flag.getStoredType());
            assertEquals(flag.getStoredType(), deprecatedName(flag), "the 0.9.1 name answers the same until removed");
            assertEquals(Boolean.TRUE, flag.getValueAsBoolean());
            assertEquals(ConfigEntryType.NUMBER, config.getConfigEntryFromFullKey("count", ALL).getType());
            assertEquals(ConfigEntryType.ENUM, config.getConfigEntryFromFullKey("variant", ALL).getType());
            }
        }

    @Test
    void schemaDefaultsAreTypedAtLoad() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration config = factory.getConfig("types");
            ConfigEntry count = config.getConfigEntryFromFullKey("count", ALL);
            assertEquals(ConfigScope.PRODUCT, count.getScope());
            assertEquals(ConfigEntryType.NUMBER, count.getType());
            assertEquals(ConfigEntryType.NUMBER, count.getStoredType(), "typed where it is declared");
            assertEquals(5, config.getInteger("count"));
            assertEquals(ConfigEntryType.BOOLEAN, config.getConfigEntryFromFullKey("flag", ALL).getStoredType());
            // a stable location naming the configuration, not an object hash code
            assertTrue(count.getLocation().toString().endsWith("schema-defaults:/types"), count.getLocation().toString());
            }
        }

    @Test
    void noTypeInTheSchemaMeansString() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            ConfigEntry plain = factory.getConfig("types").getConfigEntryFromFullKey("plain", ALL);
            assertEquals(ConfigEntryType.STRING, plain.getType());
            assertEquals("text", plain.getValueAsString());
            }
        }

    @Test
    void bytesStoredAsTextAreDecoded() throws Exception
        {
        try (ConfigFactory factory = factory("blob=AAEC/w==", "key=AAEC/w=="))
            {
            Configuration config = factory.getConfig("types");
            ConfigEntry blob = config.getConfigEntryFromFullKey("blob", ALL);
            assertEquals(ConfigEntryType.BYTES, blob.getType());
            assertEquals(ConfigEntryType.STRING, blob.getStoredType());
            assertArrayEquals(BYTES, blob.getValueAsBytes(), "the entry's own bytes are decoded, as getBytes() does");
            assertArrayEquals(BYTES, config.getBytes("blob"));
            assertEquals("AAEC/w==", blob.getValueAsString(), "the text stays as stored");
            // a secret declared BYTES: the decoded key material, not the bytes of its Base64 text
            assertArrayEquals(BYTES, config.getSecret("key").getValue());
            }
        }

    @Test
    void bytesDefaultIsDecodedAndReadsAsBase64() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration config = factory.getConfig("types");
            assertArrayEquals(BYTES, config.getBytes("blobdefault"));
            assertEquals("AAEC/w==", config.getString("blobdefault"), "as text: Base64, the form a text storage holds");
            }
        }

    @Test
    void invalidDefaultIsRejectedAndReported() throws Exception
        {
        try (ConfigFactory factory = factory())
            {
            Configuration config = factory.getConfig("types");
            assertNull(config.getInteger("broken"), "a default that does not match its TYPE is not used");
            assertTrue(config.validate().stream().anyMatch(e->e.getKind() == ConfigEvent.Kind.VALUE_REJECTED && "broken".equals(e.getKeyPath())),
                    "validate() reports it");
            }
        }

    @Test
    void rejectedEntryInTheTraceReportsItsStorageType() throws Exception
        {
        try (ConfigFactory factory = factory("count=many"))
            {
            Configuration config = factory.getConfig("types");
            assertEquals(5, config.getInteger("count"), "falls back to the default");
            ConfigEntry rejected = config.getEntryTrace("count").stream()
                    .filter(e->e.getScope() == ConfigScope.USER).findFirst().orElseThrow();
            assertFalse(rejected.getValidationResult().isValid());
            assertEquals(ConfigEntryType.STRING, rejected.getType(), "\"many\" is no NUMBER; the trace says what it is");
            }
        }
}
//___EOF___
