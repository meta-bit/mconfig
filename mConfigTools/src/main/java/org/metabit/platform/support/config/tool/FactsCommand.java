package org.metabit.platform.support.config.tool;

import org.metabit.platform.support.config.ConfigFact;
import org.metabit.platform.support.config.ConfigFactKey;
import org.metabit.platform.support.config.ConfigFactKeyInterface;
import org.metabit.platform.support.config.ConfigFactory;
import org.metabit.platform.support.config.ConfigFactoryDiagnostics;
import org.metabit.platform.support.config.ConfigFacts;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.spi.LogSafe;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * {@code mconfig facts}: what mConfig knows about where it runs (MLIB-158): each fact with its value, key forms,
 * stability, level and publisher, and whether it is conflicted.
 * <p>
 * The values come from outside (host names, environment variables, module publications); every output format escapes
 * them: HUMAN through {@link LogSafe}, CSV by quoting, JSON/YAML/TOML through their serialisers.
 * <p>
 * The tool's own factory has no facts asserted in application code ({@code setFact}); it shows what mConfig detects
 * and what the component file, the environment and modules publish.
 */
@Command(name = "facts", description = "Show what mConfig knows about where it runs: host, user, OS, and facts asserted or published.", mixinStandardHelpOptions = true)
public class FactsCommand implements Callable<Integer>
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
                ConfigFacts facts = configFactory.getFacts();
                switch (ctx.format)
                    {
                    case CSV:  printCsv(facts); break;
                    case JSON: System.out.println(OutputFormatter.toJson(toList(facts))); break;
                    case YAML: System.out.print(OutputFormatter.toYaml(toList(facts))); break;
                    case TOML: System.out.print(OutputFormatter.toToml(toList(facts))); break;
                    default:   printHuman(facts, ctx.company, ctx.application);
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

    static void printHuman(ConfigFacts facts, String company, String application)
        {
        System.out.println("Facts for "+LogSafe.text(company)+" / "+LogSafe.text(application)+":");
        if (facts.keys().isEmpty())
            {
            System.out.println("  none");
            return;
            }
        for (ConfigFactKeyInterface key : facts.keys())
            {
            ConfigFact f = facts.get(key).get();
            StringBuilder sb = new StringBuilder("  ");
            sb.append(String.format("%-12s", key.getKey())).append(" = ").append(LogSafe.text(f.getDisplayValue()));
            sb.append("  (").append(f.getLevel()).append(" by ").append(LogSafe.text(f.getPublisherID())).append(", ").append(f.getStability());
            if (f.isConflicted())
                { sb.append(", CONFLICTED with ").append(LogSafe.text(String.valueOf(f.getConflictingValues()))).append(": keys nothing"); }
            else if (key.getKeyedScope() != null)
                { sb.append(f.getKeyForms().isEmpty() ? ", no valid key form" : ", key forms "+LogSafe.text(String.valueOf(f.getKeyForms()))); }
            sb.append(')');
            System.out.println(sb);
            }
        }

    static void printCsv(ConfigFacts facts)
        {
        System.out.println("key,value,key_forms,stability,level,publisher,conflicted,conflicting_values");
        for (ConfigFactKeyInterface key : facts.keys())
            {
            ConfigFact f = facts.get(key).get();
            System.out.println(String.join(",", ModulesCommand.csv(key.getKey()), ModulesCommand.csv(f.getDisplayValue()),
                    ModulesCommand.csv(String.join(" ", f.getKeyForms())), f.getStability().name(), f.getLevel().name(),
                    ModulesCommand.csv(f.getPublisherID()), Boolean.toString(f.isConflicted()),
                    ModulesCommand.csv(String.join(" ", f.getConflictingValues()))));
            }
        }

    static List<Map<String, Object>> toList(ConfigFacts facts)
        {
        List<Map<String, Object>> list = OutputFormatter.newLinkedList();
        for (ConfigFactKeyInterface key : facts.keys())
            {
            ConfigFact f = facts.get(key).get();
            Map<String, Object> m = OutputFormatter.newLinkedMap();
            m.put("key", key.getKey());
            m.put("value", f.getDisplayValue());
            m.put("keyForms", f.getKeyForms());
            m.put("stability", f.getStability().name());
            m.put("level", f.getLevel().name());
            m.put("publisher", f.getPublisherID());
            m.put("conflicted", f.isConflicted());
            if (f.isConflicted())
                { m.put("conflictingValues", f.getConflictingValues()); }
            list.add(m);
            }
        return list;
        }

    /**
     * the context header of {@code search-paths} and {@code show}: host, user, operating system, test mode.
     *
     * @param factory the factory
     * @return one line, escaped
     */
    static String contextLine(ConfigFactory factory)
        {
        ConfigFacts facts = factory.getFacts();
        Boolean testMode = ConfigFactoryDiagnostics.settingsOf(factory).getBoolean(ConfigFeature.TEST_MODE);
        return "Context: host "+describe(facts.get(ConfigFactKey.HOST), true)+", user "+describe(facts.get(ConfigFactKey.USER), false)
               +", OS "+describe(facts.get(ConfigFactKey.OS), false)+", test mode "+(Boolean.TRUE.equals(testMode) ? "on" : "off");
        }

    private static String describe(Optional<ConfigFact> fact, boolean withStability)
        {
        if (!fact.isPresent())
            { return "unknown"; }
        ConfigFact f = fact.get();
        return LogSafe.text(f.getDisplayValue())+(f.isConflicted() ? " (CONFLICTED)" : (withStability ? " ("+f.getStability()+")" : ""));
        }
}
//___EOF___
