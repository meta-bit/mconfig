package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ModuleReport;
import org.metabit.platform.support.config.spi.LogSafe;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * {@code mconfig modules}: which modules and contributions a factory uses or refused and why, the storage order within
 * a scope, and the storage instances (MLIB-170 step 8, through {@link ConfigFactoryDiagnostics}).
 * <p>
 * The reasons may hold outside text (exception messages, file names); every output format escapes them: HUMAN through
 * {@link LogSafe}, CSV by quoting, JSON/YAML/TOML through their serialisers.
 */
@Command(name = "modules", description = "Show which modules, storages and formats mConfig uses or refused, and why.", mixinStandardHelpOptions = true)
public class ModulesCommand implements Callable<Integer>
{
    @ParentCommand
    private Main main;

    @CommandLine.Parameters(index = "0", arity = "0..1", description = "Shortened syntax: [COMPANY:]APPLICATION")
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
                ModuleReport report = ConfigFactoryDiagnostics.of(configFactory);
                switch (ctx.format)
                    {
                    case HUMAN: printHuman(report, ctx.company, ctx.application); break;
                    case CSV:   printCsv(report); break;
                    case JSON:  System.out.println(OutputFormatter.toJson(toMap(report))); break;
                    case YAML:  System.out.print(OutputFormatter.toYaml(toMap(report))); break;
                    case TOML:  System.out.print(OutputFormatter.toToml(toMap(report))); break;
                    default:    printHuman(report, ctx.company, ctx.application);
                    }
                }
            }
        catch (Exception e)
            {
            System.err.println("Error: "+LogSafe.text(String.valueOf(e.getMessage())));
            return 1;
            }
        return 0;
        }

    static void printHuman(ModuleReport report, String company, String application)
        {
        System.out.println("Modules for "+LogSafe.text(company)+" / "+LogSafe.text(application)+" (report "+report.getStatus().name().toLowerCase(Locale.ROOT)+"):");
        if (report.getStatus() == ModuleReport.Status.NOT_AVAILABLE)
            {
            System.out.println("  this factory does not report its decisions.");
            return;
            }
        System.out.println("Modules and contributions:");
        for (ModuleReport.Decision d : report.getDecisions())
            { System.out.println("  "+(d.isAccepted() ? "+ " : "- ")+LogSafe.text(d.toString())); }
        System.out.println("Storage order within a scope (highest first):");
        int rank = 0;
        for (ModuleReport.StorageRank r : report.getStorageOrder())
            { System.out.println("  "+(++rank)+". "+LogSafe.text(r.toString())); }
        System.out.println("Storage instances (in start order):");
        for (ModuleReport.StorageInstanceRecord i : report.getStorageInstances())
            { System.out.println("  "+(i.isUsed() ? "+ " : "- ")+LogSafe.text(i.toString())); }
        }

    static void printCsv(ModuleReport report)
        {
        System.out.println("section,module_or_storage,kind_or_category,id,result,reason");
        for (ModuleReport.Decision d : report.getDecisions())
            {
            row("decision", d.getModuleID(), (d.getKind() == null) ? "module" : kind(d.getKind()), d.getContributionID(),
                    d.isAccepted() ? "accepted" : "refused", d.getReason());
            }
        for (ModuleReport.StorageRank r : report.getStorageOrder())
            {
            row("order", r.getStorageID(), (r.getCategory() == null) ? null : r.getCategory().name(), null,
                    r.isExplicitlyListed() ? "listed" : null, null);
            }
        for (ModuleReport.StorageInstanceRecord i : report.getStorageInstances())
            {
            row("instance", i.getStorageID(), i.isDefaultInstance() ? "default" : "added", i.getInstanceID(),
                    i.isUsed() ? "used" : "not used", i.getReason());
            }
        }

    static Map<String, Object> toMap(ModuleReport report)
        {
        Map<String, Object> root = OutputFormatter.newLinkedMap();
        root.put("status", report.getStatus().name());
        List<Map<String, Object>> decisions = OutputFormatter.newLinkedList();
        for (ModuleReport.Decision d : report.getDecisions())
            {
            Map<String, Object> m = OutputFormatter.newLinkedMap();
            m.put("module", d.getModuleID());
            if (d.getKind() != null)
                {
                m.put("kind", kind(d.getKind()));
                m.put("id", d.getContributionID());
                }
            m.put("accepted", d.isAccepted());
            if (d.getReason() != null)
                { m.put("reason", d.getReason()); }
            decisions.add(m);
            }
        root.put("decisions", decisions);
        List<Map<String, Object>> order = OutputFormatter.newLinkedList();
        for (ModuleReport.StorageRank r : report.getStorageOrder())
            {
            Map<String, Object> m = OutputFormatter.newLinkedMap();
            m.put("storage", r.getStorageID());
            if (r.getCategory() != null)
                { m.put("category", r.getCategory().name()); }
            m.put("listed", r.isExplicitlyListed());
            order.add(m);
            }
        root.put("storageOrder", order);
        List<Map<String, Object>> instances = OutputFormatter.newLinkedList();
        for (ModuleReport.StorageInstanceRecord i : report.getStorageInstances())
            {
            Map<String, Object> m = OutputFormatter.newLinkedMap();
            m.put("storage", i.getStorageID());
            if (i.getInstanceID() != null)
                { m.put("instance", i.getInstanceID()); }
            m.put("origin", i.isDefaultInstance() ? "default" : "added");
            m.put("used", i.isUsed());
            if (i.getReason() != null)
                { m.put("reason", i.getReason()); }
            instances.add(m);
            }
        root.put("storageInstances", instances);
        return root;
        }

    private static String kind(org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind kind)
        {
        return kind.name().toLowerCase(Locale.ROOT);
        }

    private static void row(String... fields)
        {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.length; i++)
            {
            if (i > 0)
                { sb.append(','); }
            sb.append(csv(fields[i]));
            }
        System.out.println(sb);
        }

    /** RFC 4180 quoting; line breaks inside a field are escaped too, so one record stays one line. */
    static String csv(String field)
        {
        if (field == null)
            { return ""; }
        String s = LogSafe.text(field);
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0)
            { return '"'+s.replace("\"", "\"\"")+'"'; }
        return s;
        }
}
//___EOF___
