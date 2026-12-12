package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.spi.LogSafe;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleInterface;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * detects faulty single-JAR packaging by core's own service registration (MLIB-156), and per-kind service files
 * that are no longer read (MLIB-169).
 * <p>
 * Since 0.9.0 every module registers one service only, {@link ConfigModuleInterface}. Packaging that unpacks
 * dependency JARs into one without merging their {@code META-INF/services} files keeps only one of these files.
 * If core's module is missing from it, another module's file has replaced core's, and other modules' registrations
 * are probably lost the same way. For the reverse case, core's file surviving, the check knows the first-party
 * modules by name ({@link #KNOWN_PROVIDERS}): a module whose class is on the class path but which no service file
 * registers was lost. Third-party modules stay undetectable; the documentation covers it.
 * <p>
 * Internal implementation class.
 */
public final class ServiceRegistrationCheck
{
    static final String SERVICES_PREFIX = "META-INF/services/";
    static final String DOCUMENTATION   = "https://github.com/meta-bit/mconfig/blob/master/documentation/src/site/markdown/13_getting_started.md";
    static final String MIGRATION_PAGE  = "https://github.com/meta-bit/mconfig/blob/master/documentation/src/site/markdown/48_migrating_to_0_9.md";

    /** core's own providers, by the service interface whose file other modules also ship. */
    static final Map<Class<?>, List<Class<?>>> CORE_PROVIDERS;

    /** known first-party optional providers, checked when their .class resource is present on the classpath. */
    static final Map<Class<?>, List<String>> KNOWN_PROVIDERS;

    /**
     * the per-kind service files of 0.8.x, no longer read since 0.9.0. Names, not classes: some of these interfaces
     * will go with MLIB-170, the check for leftovers stays.
     */
    static final List<String> PER_KIND_SERVICES = Collections.unmodifiableList(Arrays.asList(
            "org.metabit.platform.support.config.interfaces.ConfigStorageInterface",
            "org.metabit.platform.support.config.interfaces.ConfigFormatInterface",
            "org.metabit.platform.support.config.interfaces.ConfigLoggingInterface",
            "org.metabit.platform.support.config.interfaces.ConfigFactoryComponent",
            "org.metabit.platform.support.config.interfaces.ConfigSecretsProviderInterface",
            "org.metabit.platform.support.config.schema.provider.ConfigSchemaProvider",
            "org.metabit.platform.support.config.schema.ConfigSchemaFactory",
            "org.metabit.platform.support.config.impl.ConfigFactoryInternal"));

    static
        {
        Map<Class<?>, List<Class<?>>> m = new LinkedHashMap<>();
        m.put(ConfigModuleInterface.class, Collections.<Class<?>>singletonList(CoreModule.class));
        CORE_PROVIDERS = Collections.unmodifiableMap(m);

        Map<Class<?>, List<String>> k = new LinkedHashMap<>();
        k.put(ConfigModuleInterface.class, Arrays.asList(
                "org.metabit.platform.support.config.impl.format.ini.IniFormatModule",
                "org.metabit.platform.support.config.impl.format.json.jackson.JsonJacksonFormatModule",
                "org.metabit.platform.support.config.impl.format.javaproperties.JavaPropertiesFormatModule",
                "org.metabit.platform.support.config.impl.format.raw.RawFileFormatModule",
                "org.metabit.platform.support.config.impl.format.toml.TomlFormatModule",
                "org.metabit.platform.support.config.impl.format.toml.jackson.TomlJacksonFormatModule",
                "org.metabit.platform.support.config.impl.format.yaml.jackson.YamlJacksonFormatModule",
                "org.metabit.platform.support.config.impl.format.yaml.snakeyaml.YamlSnakeYamlFormatModule",
                "org.metabit.platform.support.config.logging.Slf4jLoggingModule",
                "org.metabit.platform.support.config.util.loggers.UtilLoggersModule",
                "org.metabit.platform.support.config.schema.impl.ext.SchemaModule",
                "org.metabit.platform.support.config.impl.secrets.SecretsModule",
                "org.metabit.platform.support.config.impl.source.filesystem.FilesystemModule",
                "org.metabit.platform.support.config.impl.source.mounted.MountedSecretsModule",
                "org.metabit.platform.support.config.source.hardcoded.JarModule",
                "org.metabit.platform.support.config.source.envvar.EnvVarModule",
                "org.metabit.platform.support.config.source.vault.VaultModule",
                "org.metabit.platform.support.config.source.aws.AwsSecretsManagerModule",
                "org.metabit.platform.support.config.impl.source.kubernetes.KubernetesModule",
                "org.metabit.platform.support.config.impl.source.kubernetes.fabric8.KubernetesFabric8Module",
                "org.metabit.platform.support.config.source.zookeeper.ZooKeeperModule",
                "org.metabit.platform.support.config.source.windowsregistry.WinRegistryModule",
                "org.metabit.platform.support.config.source.windowsregistry.jni.WinRegistryJNIModule"
        ));
        KNOWN_PROVIDERS = Collections.unmodifiableMap(k);
        }

    /**
     * per-kind service files in JARs (or directories) without a module service file: such a module was written for
     * 0.8.x and is not loaded since 0.9.0. Files next to a module service file are leftovers and harmless.
     *
     * @param classLoader the class loader to check
     * @return one warning naming the files and the migration page, or null if there are none
     */
    static String findLonePerKindServiceFiles(final ClassLoader classLoader)
        {
        if (classLoader == null)
            { return null; }
        Set<String> moduleRoots = new HashSet<>();
        for (URL url : resources(classLoader, SERVICES_PREFIX+ConfigModuleInterface.class.getName()))
            { moduleRoots.add(root(url, ConfigModuleInterface.class.getName())); }
        List<String> lone = new ArrayList<>();
        for (String service : PER_KIND_SERVICES)
            {
            for (URL url : resources(classLoader, SERVICES_PREFIX+service))
                {
                if (!moduleRoots.contains(root(url, service)))
                    { lone.add(LogSafe.text(url.toString())); }
                }
            }
        if (lone.isEmpty())
            { return null; }
        return "service files of the kind used before mConfig 0.9.0 found, without a module descriptor next to them: "+lone
                +". Since 0.9.0 mConfig finds storages, formats, loggers and other contributions only through a module's "
                +"ConfigModuleInterface descriptor, so these are not loaded. See \"Own modules\" in "+MIGRATION_PAGE;
        }

    private static List<URL> resources(ClassLoader classLoader, String name)
        {
        try
            { return Collections.list(classLoader.getResources(name)); }
        catch (IOException e)
            { return Collections.emptyList(); }
        }

    /** the JAR or directory a service file sits in: its URL without the trailing "META-INF/services/name". */
    private static String root(URL url, String service)
        {
        String s = url.toString();
        String suffix = SERVICES_PREFIX+service;
        return s.endsWith(suffix) ? s.substring(0, s.length()-suffix.length()) : s;
        }

    private ServiceRegistrationCheck() { }

    /**
     * runs the check.
     *
     * @param classLoader the class loader the factory uses for its ServiceLoader lookups
     * @param settings    the factory settings
     * @param logger      the logger for the warning
     * @throws ConfigException (JAVA_SERVICE_CONFIGURATION_ERROR) unless {@link ConfigFeature#ALLOW_INCOMPLETE_SERVICE_REGISTRATION} is set
     */
    public static void check(final ClassLoader classLoader, final ConfigFactorySettings settings, final ConfigLoggingInterface logger)
            throws ConfigException
        {
        String lone = findLonePerKindServiceFiles(classLoader);
        if (lone != null)
            {
            logger.warn(lone);
            }
        String report = findMissingRegistrations(classLoader);
        if (report == null)
            {
            return;
            }
        if (settings.getBoolean(ConfigFeature.ALLOW_INCOMPLETE_SERVICE_REGISTRATION))
            {
            logger.warn(report);
            return;
            }
        throw new ConfigException(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR, report);
        }

    /**
     * @param classLoader the class loader to check
     * @return a report naming the missing registrations and the service files present, or null if there are none
     */
    static String findMissingRegistrations(final ClassLoader classLoader)
        {
        if (classLoader == null)
            {
            return null;
            }
        StringBuilder details = new StringBuilder();
        // service interfaces core provides for, and those only first-party modules provide for (ConfigModuleInterface)
        Set<Class<?>> serviceInterfaces = new LinkedHashSet<>(CORE_PROVIDERS.keySet());
        serviceInterfaces.addAll(KNOWN_PROVIDERS.keySet());
        for (Class<?> serviceInterface : serviceInterfaces)
            {
            String serviceFile = SERVICES_PREFIX+serviceInterface.getName();
            Set<String> registered = new HashSet<>();
            List<URL> serviceFileLocations = new ArrayList<>();
            readServiceFiles(classLoader, serviceFile, registered, serviceFileLocations);
            StringBuilder missing = new StringBuilder();
            for (Class<?> provider : CORE_PROVIDERS.getOrDefault(serviceInterface, Collections.<Class<?>>emptyList()))
                {
                if (!registered.contains(provider.getName()))
                    {
                    missing.append(missing.length() == 0 ? "" : ", ").append(provider.getName());
                    }
                }
            List<String> optional = KNOWN_PROVIDERS.get(serviceInterface);
            if (optional != null)
                {
                for (String providerName : optional)
                    {
                    String resource = providerName.replace('.', '/') + ".class";
                    if (classLoader.getResource(resource) != null && !registered.contains(providerName))
                        {
                        missing.append(missing.length() == 0 ? "" : ", ").append(providerName);
                        }
                    }
                }
            if (missing.length() > 0)
                {
                details.append("\n  ").append(serviceFile).append(" lacks ").append(missing)
                        .append("; present: ").append(LogSafe.text(serviceFileLocations));
                }
            }
        if (details.length() == 0)
            {
            return null;
            }
        return "mConfig did not find all of its components, likely due to faulty JAR packaging,"
                +" which also affects other modular libraries. See \"Packaging as a single JAR\" in "+DOCUMENTATION+details;
        }

    /** collects the class names listed in all service files of that name, as ServiceLoader reads them on the classpath. */
    private static void readServiceFiles(final ClassLoader classLoader, final String serviceFile, final Set<String> registered, final List<URL> locations)
        {
        Enumeration<URL> urls;
        try
            {
            urls = classLoader.getResources(serviceFile);
            }
        catch (IOException e)
            {
            return;
            }
        while (urls.hasMoreElements())
            {
            URL url = urls.nextElement();
            locations.add(url);
            try (InputStream in = url.openStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)))
                {
                String line;
                while ((line = reader.readLine()) != null)
                    {
                    int comment = line.indexOf('#');
                    if (comment >= 0)
                        {
                        line = line.substring(0, comment);
                        }
                    line = line.trim();
                    if (!line.isEmpty())
                        {
                        registered.add(line);
                        }
                    }
                }
            catch (IOException e)
                {
                // unreadable file: its entries count as not registered
                }
            }
        }
}
//___EOF___
