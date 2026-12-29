package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

import java.util.Set;
import java.util.concurrent.Callable;

@Command(name = "search-paths", description = "Show the search list and where mConfig is looking.", mixinStandardHelpOptions = true)
public class SearchPathsCommand implements Callable<Integer>
{
    @ParentCommand
    private Main main;

    @CommandLine.Parameters(index = "0", arity = "0..1", description = "Shortened syntax: [COMPANY:]APPLICATION[:SUBDIR...]:CONFIGNAME")
    private String shortened;

    @CommandLine.Mixin
    public CommonOptions commonOptions = new CommonOptions();

    @Override
    public Integer call()
        {
        if (shortened != null)
            {
            main.shortened = shortened;
            }
        Main.ConfigContext ctx = new Main.ConfigContext(main, commonOptions);
        try
            {
            ctx.validate(false, false);
            try (ConfigFactory configFactory = ctx.createBuilder().build())
                {
                // search paths we may not enter stay in the list; the library reports them as events
                Set<String> unreadable = OutputFormatter.unreadableSearchPaths(configFactory.getEvents());
                if (ctx.format == Main.OutputFormat.HUMAN)
                    {
                    String sub = (ctx.subPath != null && !ctx.subPath.isEmpty()) ? " / "+ctx.subPath : "";
                    System.out.println(FactsCommand.contextLine(configFactory));
                    System.out.println("Search paths for "+ctx.company+" / "+ctx.application+sub+":");
                    for (ConfigLocation location : configFactory.getSearchList())
                        {
                        String marker = unreadable.contains(location.toLocationString()) ? "  (unreadable)" : "";
                        String keyed = keyedTemplate(location);
                        if (keyed != null)
                            { marker += "  (keyed: "+keyed+")"; }
                        if (isShared(location))
                            { marker += "  (shared)"; }
                        String origin = origin(location);
                        if (origin != null)
                            { marker += "  (from "+origin+")"; }
                        System.out.println(" - "+location+marker);
                        }
                    // declared secret directories that are missing are not in the search list (MLIB-204)
                    for (String where : missingDeclaredDirectories(configFactory.getEvents()))
                        { System.out.println(" - "+where+"  (declared, not used: missing or unreadable)"); }
                    }
                else if (ctx.format == Main.OutputFormat.CSV)
                    {
                    System.out.println("Scope,URI,Writeable,Readable");
                    for (ConfigLocation location : configFactory.getSearchList())
                        {
                        System.out.printf("%s,%s,%b,%b%n", location.getScope(), location.toLocationString(), location.isWriteable(),
                                !unreadable.contains(location.toLocationString()));
                        }
                    }
                else if (ctx.format == Main.OutputFormat.JSON)
                    {
                    System.out.println("[");
                    int i = 0;
                    int size = configFactory.getSearchList().size();
                    for (ConfigLocation location : configFactory.getSearchList())
                        {
                        String keyed = keyedTemplate(location);
                        String origin = origin(location);
                        System.out.printf("  {\"scope\":\"%s\", \"uri\":%s, \"writeable\":%b, \"readable\":%b, \"shared\":%b%s%s}%s%n",
                                location.getScope(), OutputFormatter.toJson(location.toLocationString()), location.isWriteable(),
                                !unreadable.contains(location.toLocationString()), isShared(location),
                                (keyed != null) ? ", \"keyed\":"+OutputFormatter.toJson(keyed) : "",
                                (origin != null) ? ", \"origin\":"+OutputFormatter.toJson(origin) : "",
                                (++i < size ? "," : ""));
                        }
                    System.out.println("]");
                    }
                else if (ctx.format == Main.OutputFormat.YAML || ctx.format == Main.OutputFormat.TOML)
                    {
                    java.util.List<java.util.Map<String, Object>> data = OutputFormatter.newLinkedList();
                    for (ConfigLocation location : configFactory.getSearchList())
                        {
                        java.util.Map<String, Object> row = OutputFormatter.newLinkedMap();
                        row.put("scope", location.getScope().toString());
                        row.put("uri", location.toLocationString());
                        row.put("writeable", location.isWriteable());
                        row.put("readable", !unreadable.contains(location.toLocationString()));
                        row.put("shared", isShared(location));
                        String keyed = keyedTemplate(location);
                        if (keyed != null)
                            { row.put("keyed", keyed); }
                        String origin = origin(location);
                        if (origin != null)
                            { row.put("origin", origin); }
                        data.add(row);
                        }
                    if (ctx.format == Main.OutputFormat.YAML)
                        {
                        System.out.print(OutputFormatter.toYaml(data));
                        }
                    else
                        {
                        System.out.print(OutputFormatter.toToml(data));
                        }
                    }
                if (ctx.showEvents)
                    {
                    OutputFormatter.reportEvents(configFactory.getEvents(), ctx.format);
                    }
                return OutputFormatter.reportIncompleteness(configFactory.getEvents(), ctx.format, ctx.showEvents, 0);
                }
            }
        catch (Exception e)
            {
            System.err.println("Error: "+e.getMessage());
            return 1;
            }
        }

    /**
     * @param location a search location
     * @return the template of the keyed location it was bound from (e.g. {@code config:[HOST]:zookeeper:/mconfig/hosts/{host}}),
     * or null if it is an ordinary one
     */
    static String keyedTemplate(ConfigLocation location)
        {
        if (!(location instanceof ConfigStorageLocation))
            { return null; }
        ConfigStorageLocation parent = ((ConfigStorageLocation) location).getParent();
        return (parent == null) ? null : parent.toLocationString();
        }

    /**
     * @param events the factory's events
     * @return the locations of declared secret directories that were missing or unreadable at start; not in the search
     * list, so shown separately. Machine-readable formats report them with -E.
     */
    static java.util.Set<String> missingDeclaredDirectories(java.util.List<org.metabit.platform.support.config.ConfigEvent> events)
        {
        java.util.Set<String> found = new java.util.LinkedHashSet<>();
        if (events == null)
            { return found; }
        for (org.metabit.platform.support.config.ConfigEvent event : events)
            {
            if (org.metabit.platform.support.config.source.mounted.MountedSecretsFeatures.DIRECTORY_MISSING.equals(event.getDetailCode())
                && (event.getLocation() != null))
                { found.add(event.getLocation().toLocationString()); }
            }
        return found;
        }

    /** @return why the storage registered the location (e.g. systemd ConfigurationDirectory=), or null */
    static String origin(ConfigLocation location)
        {
        return (location instanceof ConfigStorageLocation) ? ((ConfigStorageLocation) location).getOrigin() : null;
        }

    /** @return true if others see the location too (shared storage or directory) */
    static boolean isShared(ConfigLocation location)
        {
        return (location instanceof ConfigStorageLocation) && ((ConfigStorageLocation) location).isShared();
        }
}
//___EOF___
