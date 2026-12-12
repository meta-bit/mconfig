package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigCheckedException;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.schema.ConfigSchema;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.spi.EventRecorder;
import org.metabit.platform.support.config.spi.LogSafe;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * The schemas of the modules' bootstrap configurations ({@link ConfigModuleDescriptor.BootstrapConfig}, MLIB-183).
 * <p>
 * Each schema is loaded through the declaring module's own class, never by scanning, so it is found on the class
 * path and the module path alike. It is registered under the configuration's current name (read from the name
 * feature), before any other schema; a schema of the application for the same name replaces it, with a warning.
 */
final class ModuleBootstrapSchemas
{
    /** one declaration, with the module it comes from. */
    static final class Declared
    {
        final String                                  moduleID;
        final Class<?>                                moduleClass;
        final ConfigModuleDescriptor.BootstrapConfig  config;

        Declared(String moduleID, Class<?> moduleClass, ConfigModuleDescriptor.BootstrapConfig config)
            {
            this.moduleID = moduleID;
            this.moduleClass = moduleClass;
            this.config = config;
            }
    }

    private final List<Declared>      declared;
    /** sanitized configuration name -> module ID whose schema is registered for it */
    private final Map<String, String> owners = new HashMap<>();

    ModuleBootstrapSchemas(List<Declared> declared)
        {
        this.declared = (declared == null) ? Collections.<Declared>emptyList() : new ArrayList<>(declared);
        }

    /** collect the declarations of the accepted modules. */
    static ModuleBootstrapSchemas of(List<ModuleLoader.LoadedModule> modules)
        {
        List<Declared> list = new ArrayList<>();
        for (ModuleLoader.LoadedModule m : modules)
            {
            for (ConfigModuleDescriptor.BootstrapConfig b : m.descriptor.getBootstrapConfigs())
                { list.add(new Declared(m.id(), m.moduleClass, b)); }
            }
        return new ModuleBootstrapSchemas(list);
        }

    /**
     * load and register the declared schemas. A schema that can't be loaded is reported (WARNING in the log,
     * {@code SCHEMA_ERROR} event); the configuration is then read without it.
     *
     * @param ctx the factory context; its settings give the configurations' current names
     */
    void register(ConfigFactoryInstanceContext ctx)
        {
        for (Declared d : declared)
            {
            String name;
            try
                { name = ctx.getSettings().getString(d.config.getNameFeature()); }
            catch (RuntimeException e)
                { name = null; }
            if ((name == null) || name.isEmpty())
                {
                report(ctx, d, null, "BOOTSTRAP_SCHEMA_NO_NAME", "the setting "+d.config.getNameFeature().name()+" gives no configuration name");
                continue;
                }
            String sanitized = ConfigNameSanitizer.sanitize(name);
            ConfigSchema schema;
            try
                {
                schema = load(d, ctx);
                }
            catch (IOException | ConfigCheckedException | RuntimeException e)
                {
                // the resource comes from the module's own JAR; the exception type is enough to tell the cause
                report(ctx, d, sanitized, "BOOTSTRAP_SCHEMA_UNREADABLE", "its schema could not be read ("+e.getClass().getSimpleName()+")");
                continue;
                }
            if (schema == null)
                {
                report(ctx, d, sanitized, "BOOTSTRAP_SCHEMA_MISSING", "its schema resource is missing");
                continue;
                }
            String previous = owners.get(sanitized);
            if (previous != null)
                {
                report(ctx, d, sanitized, "BOOTSTRAP_SCHEMA_CONFLICT", "the module "+previous+" uses the same configuration name; its schema is replaced");
                }
            ctx.getSchemaRepository().registerSchema(sanitized, schema);
            owners.put(sanitized, d.moduleID);
            }
        }

    /** @return the configuration names whose registered schema is still a module's */
    Set<String> ownedNames()
        {
        return new HashSet<>(owners.keySet());
        }

    /**
     * called before a schema from elsewhere (the application, schema discovery) is registered: warns if it
     * replaces a module's schema. Replacing is allowed; the application decides.
     *
     * @param sanitizedName the configuration name
     * @param origin        where the replacing schema comes from, for the message
     * @param ctx           the factory context
     */
    void noteReplacement(String sanitizedName, String origin, ConfigFactoryContext ctx)
        {
        String module = owners.remove(sanitizedName);
        if (module == null)
            { return; }
        String message = "configuration "+LogSafe.text(sanitizedName)+": the schema "+origin
                +" replaces the bootstrap schema of module "+module+" as a whole";
        ConfigLoggingInterface logger = ctx.getLogger();
        if (logger != null)
            { logger.warn(message); }
        EventRecorder.record(ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SCHEMA_WARNING)
                .detailCode("BOOTSTRAP_SCHEMA_REPLACED")
                .message(message)
                .build(), ctx);
        }

    private static ConfigSchema load(Declared d, ConfigFactoryContext ctx)
            throws IOException, ConfigCheckedException
        {
        Class<?> anchor = (d.moduleClass != null) ? d.moduleClass : ModuleBootstrapSchemas.class;
        String json;
        try (InputStream in = anchor.getResourceAsStream(d.config.getSchemaResource()))
            {
            if (in == null)
                { return null; }
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        Map<String, ConfigSchema> parsed = ConfigSchema.fromJSON(json, ctx);
        if (parsed.size() != 1)
            { throw new ConfigCheckedException(new IllegalArgumentException("a bootstrap schema file holds exactly one schema")); }
        return parsed.values().iterator().next();
        }

    private static void report(ConfigFactoryContext ctx, Declared d, String configName, String detailCode, String what)
        {
        String message = "module "+d.moduleID+", bootstrap configuration"
                +((configName != null) ? " "+LogSafe.text(configName) : "")
                +" (schema "+d.config.getSchemaResource()+"): "+what
                +"; the configuration is read without the module's schema, so its defaults and SECRET markings are missing";
        ConfigLoggingInterface logger = ctx.getLogger();
        if (logger != null)
            { logger.warn(message); }
        EventRecorder.record(ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.ERROR)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SCHEMA_ERROR)
                .detailCode(detailCode)
                .message(message)
                .build(), ctx);
        }
}
//___EOF___
