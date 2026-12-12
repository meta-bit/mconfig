package org.metabit.platform.support.config.impl.format.ini;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigLoggers;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * a malformed line makes the INI content invalid instead of being skipped (MLIB-138): line number reported,
 * never the line's content, which may hold a secret.
 */
class INIMalformedLineTest
{
    @Test
    void unclosedSectionHeaderIsRejected()
        {
        ConfigParseException e = parse("[db]\nuser=app\n[secrets\npassword=s3cr3t\n");
        assertEquals(3, e.getLine());
        assertEquals("section header without ']'", e.getErrorType());
        assertEquals("db", e.getKeyPath(), "section in effect at the error");
        }

    @Test
    void lineWithoutEqualsSignIsRejected()
        {
        ConfigParseException e = parse("[db]\nuser=app\npassword s3cr3t\n");
        assertEquals(3, e.getLine());
        assertEquals("line without '='", e.getErrorType());
        assertFalse(e.getMessage().contains("s3cr3t"), e.getMessage());
        assertFalse(String.valueOf(e.getParserDetail()).contains("s3cr3t"));
        }

    @Test
    void emptyKeyIsRejected()
        {
        assertEquals("empty key", parse("=value\n").getErrorType());
        ConfigParseException e = parse("a=1\n   = s3cr3t\n");
        assertEquals(2, e.getLine());
        assertEquals("empty key", e.getErrorType());
        assertNull(e.getKeyPath(), "no section yet");
        assertEquals(ConfigEvent.Kind.UNSUPPORTED_SYNTAX, e.getEventKind());
        assertEquals("INI_PARSE_FAILED", e.getDetailCode());
        }

    /** what Windows tools write: BOM, CRLF, comments of both kinds, blank lines, an empty value. Must still load. */
    @Test
    void realisticValidFilesStillLoad() throws Exception
        {
        String ini = "﻿; written by Notepad\r\n"
                +"# another comment\r\n"
                +"\r\n"
                +"top=1\r\n"
                +"[server]\r\n"
                +"host = example.com ; inline\r\n"
                +"empty=\r\n"
                +"url=http://x/?a=b\r\n"
                +"[  spaced section  ]\r\n"
                +"k=v\r\n";
        INIConfigLayer layer = (INIConfigLayer) format().readStream(new ByteArrayInputStream(ini.getBytes(StandardCharsets.UTF_8)), new TestConfigLocation());
        assertEquals("1", layer.getEntry("top").getValueAsString(), "BOM does not become part of the first key");
        assertEquals("example.com", layer.getEntry("server/host").getValueAsString().trim());
        assertEquals("", layer.getEntry("server/empty").getValueAsString());
        assertEquals("http://x/?a=b", layer.getEntry("server/url").getValueAsString().trim(), "only the first '=' separates");
        assertEquals("v", layer.getEntry("spaced section/k").getValueAsString());
        }

    private static ConfigParseException parse(String ini)
        {
        return assertThrows(ConfigParseException.class,
                ()->format().readStream(new ByteArrayInputStream(ini.getBytes(StandardCharsets.UTF_8)), new TestConfigLocation()));
        }

    private static INIFileFormat format()
        {
        INIFileFormat format = new INIFileFormat();
        format.testComponent(FactorySettings.of(Map.of()), ConfigLoggers.none());
        return format;
        }

    static final class TestConfigLocation implements ConfigStorageLocation
        {
        @Override public String toLocationString() { return "test://ini"; }
        @Override public URI getURI(String key, String optionalFragment) { return URI.create("test://ini"); }
        @Override public ConfigScope getScope() { return ConfigScope.SESSION; }
        @Override public boolean isWriteable() { return true; }
        @Override public ConfigStorageInstance getStorage() { return null; }
        @Override public Object getHandle() { return null; }
        @Override public ConfigFormatInterface getStorageFormat() { return null; }
        @Override public ConfigStorageLocation getParent() { return null; }
        @Override public ConfigStorageLocation child(ConfigFormatInterface format, Object handle) { return ConfigStorageLocations.of(ConfigScope.SESSION, new TestStorage(), null, null).child(format, handle); }
        @Override public ConfigStorageLocation derive(Path file) { return this; }
        }

    /** dummy storage, only there to give locations created through the public API something to belong to. */
    static final class TestStorage implements ConfigStorageInstance
        {
        @Override public String getProviderID() { return "test"; }
        @Override public String getInstanceID() { return "test"; }
        @Override public boolean init(ConfigFactoryContext ctx) { return true; }
        @Override public void close() { }
        @Override public boolean isGenerallyWriteable() { return true; }
        @Override public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment) { return URI.create("test://ini"); }
        @Override public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg) { }
        @Override public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration) { return null; }
        @Override public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location) { return Collections.emptySet(); }
        @Override public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle) { return false; }
        @Override public void triggerChangeCheck(Object storageInstanceHandle) { }
        }
}
//___EOF___
