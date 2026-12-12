package org.metabit.platform.support.config.mockups;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.net.URI;
import java.nio.file.Path;

/**
 * Mock implementation of ConfigStorageLocation for testing purposes.
 */
public class MockConfigLocation implements ConfigStorageLocation
    {
    private final ConfigScope scope;
    private final String description;

    public MockConfigLocation(ConfigScope scope, String description)
        {
        this.scope = scope;
        this.description = description;
        }

    @Override public String toLocationString() { return description; }
    @Override public URI getURI(String key, String optionalFragment) { return null; }
    @Override public ConfigScope getScope() { return scope; }
    @Override public boolean isWriteable() { return false; }
    @Override public ConfigStorageInstance getStorage() { return null; }
    @Override public Object getHandle() { return null; }
    @Override public ConfigFormatInterface getStorageFormat() { return null; }
    @Override public ConfigStorageLocation getParent() { return null; }
    @Override public ConfigStorageLocation child(ConfigFormatInterface format, Object handle) { return null; }
    @Override public ConfigStorageLocation derive(Path file) { return null; }
    @Override public String toString() { return description; }
    }
//___EOF___
