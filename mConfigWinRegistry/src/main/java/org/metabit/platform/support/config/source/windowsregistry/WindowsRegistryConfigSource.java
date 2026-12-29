package org.metabit.platform.support.config.source.windowsregistry;

import jnr.ffi.byref.PointerByReference;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.InMemoryLayer;
import org.metabit.platform.support.config.facts.OperatingSystem;
import org.metabit.platform.support.config.facts.PlatformDetection;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * accesses the Windows Registry as config source, if on a Windows OS.
 */
public class WindowsRegistryConfigSource implements ConfigStorageInstance
{
    /** the storage ID. */
    public static final String STORAGE_ID = "registry";

    private ConfigLoggingInterface           logger;
    private Integer hkcu;
    private Integer hklm;
    private String  basePath;
    private WindowsRegistryFormat winRegistryFormat;
    private ConfigFactoryContext ctx;
    private List<ConfigStorageLocation> defaultLocations = Collections.emptyList();

    private static class RegistryLocation
        {
        final int    hive;
        final String path;

        RegistryLocation(int hive, String path)
            {
            this.hive = hive;
            this.path = path;
            }

        @Override
        public boolean equals(Object o)
            {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            RegistryLocation that = (RegistryLocation) o;
            return hive == that.hive && java.util.Objects.equals(path, that.path);
            }

        @Override
        public int hashCode()
            {
            return java.util.Objects.hash(hive, path);
            }

        @Override
        public String toString()
            {
            String hiveStr = "UNKNOWN";
            if (hive == Advapi32.HKEY_CURRENT_USER) hiveStr = "HKCU";
            else if (hive == Advapi32.HKEY_LOCAL_MACHINE) hiveStr = "HKLM";
            return hiveStr + "\\" + path;
            }
        }

    @Override
    public String getProviderID() { return STORAGE_ID; }

    @Override
    public String getInstanceID() { return STORAGE_ID; }

    /**
     * may the storage run here: on Windows only. The provider's test() (WinRegistryModule).
     *
     * @param settings settings to use
     * @param logger   logger to use
     * @return true on Windows
     */
    public static boolean runsHere(FactorySettings settings, ConfigLoggingInterface logger)
        {
        return PlatformDetection.operatingSystem() == OperatingSystem.WINDOWS;
        }

    /**
     * initialize the config source: base paths and its default locations.
     *
     * @param ctx the factory's context
     * @return true
     */
    @Override
    public boolean init(ConfigFactoryContext ctx)
        {
        this.ctx = ctx;
        this.logger = ctx.getLogger();
        if (PlatformDetection.operatingSystem() != OperatingSystem.WINDOWS)
            {
            return true; // Silently disable on non-Windows
            }

        this.winRegistryFormat = new WindowsRegistryFormat();
        this.basePath = ctx.getSettings().getString(WinRegistryFeatures.WINDOWS_REGISTRY_BASE_PATH);
        if (this.basePath == null)
            {
            String companyName = ctx.getSettings().getString(ConfigFeature.COMPANY_NAME);
            String applicationName = ctx.getSettings().getString(ConfigFeature.APPLICATION_NAME);
            if (companyName == null || companyName.trim().isEmpty())
                {
                this.basePath = "Software\\" + applicationName;
                }
            else
                {
                this.basePath = "Software\\" + companyName + "\\" + applicationName;
                }
            }

        this.hkcu = Advapi32.HKEY_CURRENT_USER;
        this.hklm = Advapi32.HKEY_LOCAL_MACHINE; // read-only for non-elevated processes.

        String companyName2 = ctx.getSettings().getString(ConfigFeature.COMPANY_NAME);
        String applicationName2 = ctx.getSettings().getString(ConfigFeature.APPLICATION_NAME);
        String gpoPath;
        if (companyName2 == null || companyName2.trim().isEmpty())
            {
            gpoPath = "Software\\Policies\\" + applicationName2;
            }
        else
            {
            gpoPath = "Software\\Policies\\" + companyName2 + "\\" + applicationName2;
            }

        List<ConfigStorageLocation> locations = new ArrayList<>();
        // 1. POLICY Scope: Explicitly for GPO (Mandatory/Read-Only)
        locations.add(ConfigStorageLocations.of(ConfigScope.POLICY, this, winRegistryFormat, new RegistryLocation(hkcu, gpoPath)));
        locations.add(ConfigStorageLocations.of(ConfigScope.POLICY, this, winRegistryFormat, new RegistryLocation(hklm, gpoPath)));

        // 2. USER Scope: Standard HKCU (Mutable)
        locations.add(ConfigStorageLocations.of(ConfigScope.USER, this, winRegistryFormat, new RegistryLocation(hkcu, basePath)));

        // 3. HOST Scope: Standard HKLM (Hardware Defaults)
        // this is expected to be read-only for non-elevated processes.
        // @TODO needs to handle AccessDeniedException (or request elevation) for writing
        locations.add(ConfigStorageLocations.of(ConfigScope.HOST, this, winRegistryFormat, new RegistryLocation(hklm, basePath)));
        this.defaultLocations = locations;
        return true;
        }

    /** {@inheritDoc} Group policy (POLICY, HKCU and HKLM), HKCU (USER), HKLM (HOST); none outside Windows. */
    @Override
    public List<ConfigStorageLocation> getDefaultLocations()
        {
        return defaultLocations;
        }

    @Override
    public void close()
        {
        }

    @Override
    public boolean isGenerallyWriteable()
        {
        return false; 
        }

    @Override
    public URI getURIforConfigLocation(ConfigStorageLocation configLocation, String key, String optionalFragment)
        {
        if (configLocation.getStorage() != this)
            throw new ConfigException(ConfigException.ConfigExceptionReason.CODE_LOGIC_ERROR);
        String hive = "invalid";
        Object handle = configLocation.getHandle();
        int hiveInt = 0;
        if (handle instanceof RegistryLocation)
            {
            hiveInt = ((RegistryLocation) handle).hive;
            }
        else if (handle instanceof Integer)
            {
            hiveInt = (Integer) handle;
            }

        if (hkcu.equals(hiveInt))
            hive = "HKCU";
        else if (hklm.equals(hiveInt))
            hive = "HKLM";

        String keyString = (key == null) ? "" : URLEncoder.encode(key, StandardCharsets.UTF_8);
        String locationString = URLEncoder.encode(configLocation.toLocationString(), StandardCharsets.UTF_8);
        String uristring = String.format("mconfig:winregistry/%s/%s/%s", hive, locationString, keyString);
        if (optionalFragment != null)
            uristring += "#"+org.metabit.platform.support.config.spi.UriFragments.encode(optionalFragment);
        return URI.create(uristring);
        }

    @Override
    public void updateConfigurationLayers(String sanitizedConfigName, ConfigStorageLocation possibleSource, LayeredConfigurationInterface layeredCfg)
        {
        Object handle = possibleSource.getHandle();
        int hive;
        String path;

        if (handle instanceof RegistryLocation)
            {
            hive = ((RegistryLocation) handle).hive;
            path = ((RegistryLocation) handle).path;
            }
        else if (handle instanceof Integer)
            {
            hive = (Integer) handle;
            path = basePath;
            }
        else
            {
            return;
            }

        String fullPath = path;
        if (sanitizedConfigName != null && !sanitizedConfigName.isEmpty())
            {
            fullPath += "\\" + sanitizedConfigName;
            }

        PointerByReference phKey = new PointerByReference();
        int result = Advapi32.INSTANCE.RegOpenKeyExA(hive, fullPath, 0, Advapi32.KEY_READ, phKey);
        if (result != Advapi32.ERROR_SUCCESS)
            {
            return;
            }

        int hKey = (int) phKey.getValue().address();
        try
            {
            ConfigLayerInterface layer = readKeyToLayer(hKey, possibleSource);
            if (layer != null)
                {
                layeredCfg.add(layer, possibleSource);
                }
            }
        finally
            {
            Advapi32.INSTANCE.RegCloseKey(hKey);
            }
        }

    private void readValuesIntoLayer(int hKey, String prefix, InMemoryLayer layer, ConfigEntryMetadata meta)
        {
        int index = 0;
        byte[] valueNameBuffer = new byte[16384];
        jnr.ffi.byref.IntByReference valueNameLen = new jnr.ffi.byref.IntByReference();
        jnr.ffi.byref.IntByReference type = new jnr.ffi.byref.IntByReference();
        byte[] dataBuffer = new byte[65536];
        jnr.ffi.byref.IntByReference dataLen = new jnr.ffi.byref.IntByReference();

        while (true)
            {
            valueNameLen = new jnr.ffi.byref.IntByReference(valueNameBuffer.length);
            dataLen = new jnr.ffi.byref.IntByReference(dataBuffer.length);
            int res = Advapi32.INSTANCE.RegEnumValueA(hKey, index, valueNameBuffer, valueNameLen, null, type, dataBuffer, dataLen);
            
            if (res == Advapi32.ERROR_NO_MORE_ITEMS)
                {
                break;
                }
            
            if (res == Advapi32.ERROR_SUCCESS)
                {
                String name = new String(valueNameBuffer, 0, valueNameLen.intValue(), StandardCharsets.UTF_8);
                if (dataLen.intValue() > Advapi32.MAX_VALUE_SIZE)
                    {
                    if (prefix == null || prefix.isEmpty())
                        {
                        logger.warn("Registry value '%s' exceeds the recommended limit of %d bytes. " +
                                    "Microsoft recommends storing values larger than this as files. " +
                                    "See: https://learn.microsoft.com/en-us/troubleshoot/windows-server/performance/windows-registry-advanced-users " +
                                    "mConfigFormatRawFile module provides blobs and large text file types.",
                                    LogSafe.text(name), Advapi32.MAX_VALUE_SIZE);
                        }
                    else
                        {
                        logger.warn("Registry value '%s' (with prefix '%s') exceeds the recommended limit of %d bytes. " +
                                    "Microsoft recommends storing values larger than this as files. " +
                                    "See: https://learn.microsoft.com/en-us/troubleshoot/windows-server/performance/windows-registry-advanced-users",
                                    LogSafe.text(name), LogSafe.text(prefix), Advapi32.MAX_VALUE_SIZE);
                        }
                    }
                String key = (prefix == null || prefix.isEmpty()) ? name : prefix + "/" + name;
                byte[] actualData = new byte[dataLen.intValue()];
                System.arraycopy(dataBuffer, 0, actualData, 0, dataLen.intValue());
                
                Object value = winRegistryFormat.convertRegistryValue(type.intValue(), actualData);
                ConfigEntryType configType = winRegistryFormat.mapRegistryTypeToConfigType(type.intValue());
                
                GenericConfigEntryLeaf entry = new GenericConfigEntryLeaf(key, value, configType, meta);
                layer.putEntry(key, entry);
                }
            index++;
            }
        }

    private ConfigLayerInterface readKeyToLayer(int hKey, ConfigStorageLocation location)
        {
        InMemoryLayer layer = new InMemoryLayer(ctx, location, location.getScope());
        ConfigEntryMetadata meta = ConfigEntryMetadata.ofLayer(layer);

        // Enumerate values
        readValuesIntoLayer(hKey, null, layer, meta);

        // Recursively enumerate subkeys
        int index = 0;
        byte[] subKeyBuffer = new byte[256];
        jnr.ffi.byref.IntByReference subKeyLen = new jnr.ffi.byref.IntByReference();
        while (true)
            {
            subKeyLen = new jnr.ffi.byref.IntByReference(subKeyBuffer.length);
            int res = Advapi32.INSTANCE.RegEnumKeyExA(hKey, index, subKeyBuffer, subKeyLen, null, null, null, null);
            
            if (res == Advapi32.ERROR_NO_MORE_ITEMS)
                {
                break;
                }
            
            if (res == Advapi32.ERROR_SUCCESS)
                {
                String subKeyName = new String(subKeyBuffer, 0, subKeyLen.intValue(), StandardCharsets.UTF_8);
                jnr.ffi.byref.PointerByReference phSubKey = new jnr.ffi.byref.PointerByReference();
                int openRes = Advapi32.INSTANCE.RegOpenKeyExA(hKey, subKeyName, 0, Advapi32.KEY_READ, phSubKey);
                if (openRes == Advapi32.ERROR_SUCCESS)
                    {
                    int hSubKey = (int) phSubKey.getValue().address();
                    try
                        {
                        readSubKeyToLayer(hSubKey, subKeyName, layer, meta);
                        }
                    finally
                        {
                        Advapi32.INSTANCE.RegCloseKey(hSubKey);
                        }
                    }
                }
            index++;
            }

        return layer.isEmpty() ? null : layer;
    }

    private void readSubKeyToLayer(int hKey, String prefix, InMemoryLayer layer, ConfigEntryMetadata meta)
        {
        // Enumerate values in subkey
        readValuesIntoLayer(hKey, prefix, layer, meta);

        // Recursively enumerate sub-subkeys
        int index = 0;
        byte[] subKeyBuffer = new byte[256];
        jnr.ffi.byref.IntByReference subKeyLen = new jnr.ffi.byref.IntByReference();
        while (true)
            {
            subKeyLen = new jnr.ffi.byref.IntByReference(subKeyBuffer.length);
            int res = Advapi32.INSTANCE.RegEnumKeyExA(hKey, index, subKeyBuffer, subKeyLen, null, null, null, null);
            
            if (res == Advapi32.ERROR_NO_MORE_ITEMS)
                {
                break;
                }
            
            if (res == Advapi32.ERROR_SUCCESS)
                {
                String subKeyName = new String(subKeyBuffer, 0, subKeyLen.intValue(), StandardCharsets.UTF_8);
                jnr.ffi.byref.PointerByReference phSubKey = new jnr.ffi.byref.PointerByReference();
                int openRes = Advapi32.INSTANCE.RegOpenKeyExA(hKey, subKeyName, 0, Advapi32.KEY_READ, phSubKey);
                if (openRes == Advapi32.ERROR_SUCCESS)
                    {
                    int hSubKey = (int) phSubKey.getValue().address();
                    try
                        {
                        readSubKeyToLayer(hSubKey, prefix + "/" + subKeyName, layer, meta);
                        }
                    finally
                        {
                        Advapi32.INSTANCE.RegCloseKey(hSubKey);
                        }
                    }
                }
            index++;
            }
        }

    @Override
    public ConfigLayerInterface createConfigurationLayer(String configName, ConfigStorageLocation location, ConfigSchema configScheme, LayeredConfigurationInterface layeredConfiguration)
        {
        return null;
        }

    // updateBlobConfigurations: the default (nothing)

    @Override
    public Set<ConfigDiscoveryInfo> listAvailableConfigurations(ConfigStorageLocation location)
        {
        Set<ConfigDiscoveryInfo> configurations = new HashSet<>();
        if (PlatformDetection.operatingSystem() != OperatingSystem.WINDOWS)
            {
            return configurations;
            }

        Object handle = location.getHandle();
        int hive;
        String path;

        if (handle instanceof RegistryLocation)
            {
            hive = ((RegistryLocation) handle).hive;
            path = ((RegistryLocation) handle).path;
            }
        else if (handle instanceof Integer)
            {
            hive = (Integer) handle;
            path = basePath;
            }
        else
            {
            return configurations;
            }

        // We list subkeys under the path as potential configuration names
        PointerByReference phKey = new PointerByReference();
        int result = Advapi32.INSTANCE.RegOpenKeyExA(hive, path, 0, Advapi32.KEY_READ, phKey);
        if (result != Advapi32.ERROR_SUCCESS)
            {
            return configurations;
            }

        int hKey = (int) phKey.getValue().address();
        try
            {
            int index = 0;
            byte[] subKeyBuffer = new byte[256];
            while (true)
                {
                jnr.ffi.byref.IntByReference subKeyLen = new jnr.ffi.byref.IntByReference(subKeyBuffer.length);
                int res = Advapi32.INSTANCE.RegEnumKeyExA(hKey, index, subKeyBuffer, subKeyLen, null, null, null, null);

                if (res == Advapi32.ERROR_NO_MORE_ITEMS)
                    {
                    break;
                    }

                if (res == Advapi32.ERROR_SUCCESS)
                    {
                    String subKeyName = new String(subKeyBuffer, 0, subKeyLen.intValue(), StandardCharsets.UTF_8);
                    URI uri = getURIforConfigLocation(location, subKeyName, null);
                    configurations.add(new ConfigDiscoveryInfo(subKeyName, location.getScope(), uri, winRegistryFormat.getFormatID(), false));
                    }
                index++;
                }
            }
        finally
            {
            Advapi32.INSTANCE.RegCloseKey(hKey);
            }

        return configurations;
        }

    @Override
    public boolean hasChangedSincePreviousCheck(Object storageInstanceHandle)
        {
        // no change check for the registry yet: changes are read at the next start. "Always changed" (before 0.9.1)
        // would now mean reading the registry anew at every check interval.
        return false;
        }

    @Override
    public void triggerChangeCheck(Object storageInstanceHandle)
        {
        }
}
