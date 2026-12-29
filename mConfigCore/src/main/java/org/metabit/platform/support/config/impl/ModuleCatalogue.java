package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigFeatureInterface;
import org.metabit.platform.support.config.ConfigFeatureRegistry;
import org.metabit.platform.support.config.ModuleReport;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.Capability;

import java.math.BigDecimal;
import java.util.*;

/**
 * checks module descriptors against the module rules and decides which modules a factory uses.
 * <p>
 * Two stages, both inside {@code build()}:
 * <ol>
 *     <li>{@link #checkDefinitions(List)}, before any setting is read: the prefix rule, reserved core names,
 *     and agreement of feature definitions between modules. Accepted modules' features and aliases are registered
 *     in {@link ConfigFeatureRegistry}.</li>
 *     <li>{@link #select(Collection)}, once the settings are final: {@code DISABLED_MODULE_IDS}, then capability
 *     exclusion. Two or more modules declaring the same capability are all refused.</li>
 * </ol>
 * A refused module's storages and formats are left out ({@link #getExcludedStorageIDs()},
 * {@link #getExcludedFormatIDs()}). {@code build()} does not fail on a refusal; it warns.
 * <p>
 * Internal implementation class.
 */
final class ModuleCatalogue
{
    private final Map<String, ModuleLoader.LoadedModule> accepted = new LinkedHashMap<>(); // by module ID
    private final Map<String, ModuleLoader.LoadedModule> refused  = new LinkedHashMap<>(); // by module ID
    private final Map<String, ModuleLoader.LoadedModule> disabled = new LinkedHashMap<>(); // by module ID
    private final Map<String, String>                    reasons  = new LinkedHashMap<>(); // module ID -> why refused or disabled
    private       FeatureCatalogue                       catalogue = new FeatureCatalogue();
    private final Set<String>                            reported = new LinkedHashSet<>();  // warnings already issued
    private final List<String>                           warnings = new ArrayList<>();
    private final List<ConfigEvent>                      events   = new ArrayList<>();

    /**
     * stage 1: check all modules seen so far and register the accepted ones' features. May be called again
     * with a longer list (a class loader known only later); the result is recomputed for the whole list.
     *
     * @param modules all loaded modules
     */
    @SuppressWarnings("deprecation") // ConfigFeatureRegistry is still filled for lookups before a factory exists
    void checkDefinitions(List<ModuleLoader.LoadedModule> modules)
        {
        accepted.clear();
        refused.clear();
        reasons.clear();
        Map<String, String> reasons = new LinkedHashMap<>(); // module ID -> first reason

        // duplicate module IDs: two classes claim to be the same module
        Map<String, List<ModuleLoader.LoadedModule>> byID = new LinkedHashMap<>();
        for (ModuleLoader.LoadedModule m : modules)
            { byID.computeIfAbsent(m.id(), k->new ArrayList<>()).add(m); }
        for (Map.Entry<String, List<ModuleLoader.LoadedModule>> e : byID.entrySet())
            {
            if (e.getValue().size() > 1)
                {
                List<String> classes = new ArrayList<>();
                for (ModuleLoader.LoadedModule m : e.getValue())
                    { classes.add(m.className); }
                refuse(reasons, e.getKey(), "the module ID is declared by several classes "+classes);
                }
            }

        // rules for each module on its own
        Set<String> coreNames = new HashSet<>();
        for (ConfigFeature f : ConfigFeature.values())
            { coreNames.add(f.name()); }
        coreNames.addAll(RuntimeConfigurator.CORE_RUNTIME_SETTINGS); // MCONFIG_RUNTIME_<name> of core's own
        for (ModuleLoader.LoadedModule m : modules)
            {
            String problem = checkOwnRules(m.descriptor, coreNames);
            if (problem != null)
                { refuse(reasons, m.id(), problem); }
            }

        // rules between modules
        List<ModuleLoader.LoadedModule> candidates = new ArrayList<>();
        for (ModuleLoader.LoadedModule m : modules)
            {
            if (!reasons.containsKey(m.id()))
                { candidates.add(m); }
            }
        checkPrefixesBetweenModules(candidates, reasons);
        checkDefinitionsBetweenModules(candidates, reasons);

        for (ModuleLoader.LoadedModule m : modules)
            {
            String reason = reasons.get(m.id());
            if (reason == null)
                {
                accepted.put(m.id(), m);
                continue;
                }
            refused.put(m.id(), m);
            reasons.put(m.id(), reason);
            warnOnce("mConfig module "+m.id()+" refused: "+reason+". Its features, storages and formats are not used.");
            }

        // this factory's catalogue (phase 1); the static registry only serves name lookups before a factory exists,
        // e.g. setFeature(String, ...) on a later builder (deprecated, MLIB-169)
        FeatureCatalogue fresh = new FeatureCatalogue();
        for (ModuleLoader.LoadedModule m : accepted.values())
            {
            for (ConfigFeatureInterface f : m.descriptor.getFeatures())
                {
                fresh.add(f);
                ConfigFeatureRegistry.register(f);
                }
            for (Map.Entry<String, ConfigFeatureInterface> a : m.descriptor.getDeprecatedAliases().entrySet())
                {
                fresh.addAlias(a.getKey(), a.getValue());
                ConfigFeatureRegistry.registerDeprecatedAlias(a.getKey(), a.getValue());
                }
            }
        catalogue = fresh;
        }

    /** @return the features of core and the modules accepted by the last {@link #checkDefinitions(List)} */
    FeatureCatalogue getFeatureCatalogue() { return catalogue; }

    /**
     * stage 2: apply {@code DISABLED_MODULE_IDS}, then refuse all modules sharing a capability.
     *
     * @param disabledModuleIDs the value of {@code DISABLED_MODULE_IDS}; may be null
     */
    void select(Collection<String> disabledModuleIDs)
        {
        if (disabledModuleIDs != null)
            {
            for (String id : disabledModuleIDs)
                {
                if (CoreModule.MODULE_ID.equals(id))
                    {
                    warnOnce("DISABLED_MODULE_IDS lists "+CoreModule.MODULE_ID+"; mConfig's core module can't be disabled, the entry is ignored.");
                    continue;
                    }
                ModuleLoader.LoadedModule m = accepted.remove(id);
                if (m != null)
                    {
                    disabled.put(id, m);
                    reasons.put(id, "listed in DISABLED_MODULE_IDS");
                    }
                }
            }

        Map<String, List<String>> byCapability = new LinkedHashMap<>();
        for (ModuleLoader.LoadedModule m : accepted.values())
            {
            for (Capability c : m.descriptor.getCapabilities())
                { byCapability.computeIfAbsent(c.getId(), k->new ArrayList<>()).add(m.id()); }
            }
        for (Map.Entry<String, List<String>> e : byCapability.entrySet())
            {
            List<String> ids = e.getValue();
            if (ids.size() < 2)
                { continue; }
            for (String id : ids)
                {
                ModuleLoader.LoadedModule m = accepted.remove(id);
                if (m != null)
                    {
                    refused.put(id, m);
                    reasons.put(id, "modules "+ids+" all provide capability "+e.getKey());
                    }
                }
            String fix = describeFix(ids);
            String message = "mConfig modules "+ids+" all provide capability "+e.getKey()+"; only one may. All of them are refused, "
                    +"so none of their storages or formats is used.";
            warnOnce(message+" "+fix);
            Map<String, String> attrs = new LinkedHashMap<>();
            attrs.put("capability", e.getKey());
            attrs.put("modules", String.join(",", ids));
            events.add(ConfigEventBuilder.create()
                    .severity(ConfigEvent.Severity.WARNING)
                    .domain(ConfigEvent.Domain.DISCOVERY)
                    .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                    .detailCode("MODULE_CAPABILITY_CONFLICT")
                    .message(message)
                    .attributes(attrs)
                    .remediation(ConfigEvent.Remediation.NONE)
                    .remediationMessage(fix)
                    .build());
            }
        }

    /** @return IDs of storages contributed by refused or disabled modules */
    Set<String> getExcludedStorageIDs()
        {
        Set<String> ids = new LinkedHashSet<>();
        for (ModuleLoader.LoadedModule m : excludedModules())
            { ids.addAll(m.descriptor.getStorageIDs()); }
        return ids;
        }

    /** @return IDs of formats contributed by refused or disabled modules */
    Set<String> getExcludedFormatIDs()
        {
        Set<String> ids = new LinkedHashSet<>();
        for (ModuleLoader.LoadedModule m : excludedModules())
            { ids.addAll(m.descriptor.getFormatIDs()); }
        return ids;
        }

    /**
     * @return the runtime settings the accepted modules offer, name (without {@code MCONFIG_RUNTIME_}, upper case)
     * to feature. Names start with the module's own prefixes, which do not overlap, so they are unique.
     * <p>
     * A deprecated alias of a feature its module offers as a runtime setting is a runtime setting too, under the alias
     * name (e.g. {@code MCONFIG_RUNTIME_FILE_MAX_SIZE}, from before the setting moved out of core); a real runtime
     * setting of the same name wins.
     */
    Map<String, ConfigFeatureInterface> getRuntimeSettings()
        {
        Map<String, ConfigFeatureInterface> result = new LinkedHashMap<>();
        for (ModuleLoader.LoadedModule m : accepted.values())
            {
            for (Map.Entry<String, ConfigFeatureInterface> e : m.descriptor.getRuntimeSettings().entrySet())
                { result.put(e.getKey().toUpperCase(Locale.ROOT), e.getValue()); }
            }
        for (ModuleLoader.LoadedModule m : accepted.values())
            {
            Collection<ConfigFeatureInterface> offered = m.descriptor.getRuntimeSettings().values();
            for (Map.Entry<String, ConfigFeatureInterface> a : m.descriptor.getDeprecatedAliases().entrySet())
                {
                if (offered.contains(a.getValue()))
                    { result.putIfAbsent(a.getKey().toUpperCase(Locale.ROOT), a.getValue()); }
                }
            }
        return result;
        }

    /**
     * @return one selection record per module seen: accepted, refused (rule violation, capability conflict) or
     * disabled, with the reason. In use after {@link #select(Collection)}.
     */
    List<ModuleReport.Decision> getModuleRecords()
        {
        List<ModuleReport.Decision> list = new ArrayList<>();
        for (String id : accepted.keySet())
            { list.add(new ModuleReport.Decision(id, null, null, true, null)); }
        for (String id : refused.keySet())
            { list.add(new ModuleReport.Decision(id, null, null, false, reasons.get(id))); }
        for (String id : disabled.keySet())
            { list.add(new ModuleReport.Decision(id, null, null, false, reasons.get(id))); }
        return list;
        }

    /** @return the modules in use, in load order */
    List<ModuleLoader.LoadedModule> getAcceptedModules() { return new ArrayList<>(accepted.values()); }

    /** @return IDs of the modules in use */
    Set<String> getAcceptedModuleIDs() { return Collections.unmodifiableSet(accepted.keySet()); }

    /** @return IDs of refused modules (rule violations, capability conflicts) */
    Set<String> getRefusedModuleIDs() { return Collections.unmodifiableSet(refused.keySet()); }

    /** @return IDs of modules switched off by {@code DISABLED_MODULE_IDS} */
    Set<String> getDisabledModuleIDs() { return Collections.unmodifiableSet(disabled.keySet()); }

    /** @return warnings not yet handed out; the list is cleared */
    List<String> drainWarnings()
        {
        List<String> copy = new ArrayList<>(warnings);
        warnings.clear();
        return copy;
        }

    /** @return events not yet handed out, for the factory's event list; the list is cleared */
    List<ConfigEvent> drainEvents()
        {
        List<ConfigEvent> copy = new ArrayList<>(events);
        events.clear();
        return copy;
        }

    // ---------------------------------------------------------------------------------------------------------

    private List<ModuleLoader.LoadedModule> excludedModules()
        {
        List<ModuleLoader.LoadedModule> list = new ArrayList<>(refused.values());
        list.addAll(disabled.values());
        return list;
        }

    private static String describeFix(List<String> ids)
        {
        if (ids.size() == 2)
            {
            return "Set DISABLED_MODULE_IDS="+ids.get(0)+" to use "+ids.get(1)+", or DISABLED_MODULE_IDS="+ids.get(1)+" to use "+ids.get(0)+"; "
                    +"or remove one of them from the class path.";
            }
        return "List all but one of them in DISABLED_MODULE_IDS, or remove them from the class path.";
        }

    private static String checkOwnRules(ConfigModuleDescriptor d, Set<String> coreNames)
        {
        List<Capability> caps = d.getCapabilities();
        for (int i = 0; i < caps.size(); i++)
            {
            for (int j = i+1; j < caps.size(); j++)
                {
                if (prefixesOverlap(caps.get(i).getPrefix(), caps.get(j).getPrefix()))
                    { return "the prefixes of its capabilities "+caps.get(i)+" and "+caps.get(j)+" overlap"; }
                }
            }
        for (Capability c : caps)
            {
            for (String core : coreNames)
                {
                if (core.startsWith(c.getPrefix()))
                    { return "its feature prefix "+c.getPrefix()+" is the beginning of the core feature name "+core; }
                }
            }
        for (ConfigFeatureInterface f : d.getFeatures())
            {
            if (isCoreName(f.name(), coreNames))
                { return "its feature "+f.name()+" uses a core feature name"; }
            if (prefixOf(f.name(), caps) == null)
                {
                return caps.isEmpty()
                        ? "it defines feature "+f.name()+" but declares no capability whose prefix the name could start with"
                        : "its feature "+f.name()+" does not start with the prefix of one of its capabilities "+caps;
                }
            }
        for (String alias : d.getDeprecatedAliases().keySet())
            {
            if (isCoreName(alias, coreNames))
                { return "its deprecated alias "+alias+" uses a core feature name"; }
            }
        for (String runtimeName : d.getRuntimeSettings().keySet())
            {
            if (isCoreName(runtimeName, coreNames))
                { return "its runtime setting "+runtimeName+" uses a core name"; }
            if (prefixOf(runtimeName, caps) == null)
                { return "its runtime setting "+runtimeName+" does not start with the prefix of one of its capabilities "+caps; }
            }
        return null;
        }

    private static void checkPrefixesBetweenModules(List<ModuleLoader.LoadedModule> candidates, Map<String, String> reasons)
        {
        for (int i = 0; i < candidates.size(); i++)
            {
            for (int j = i+1; j < candidates.size(); j++)
                {
                ModuleLoader.LoadedModule a = candidates.get(i);
                ModuleLoader.LoadedModule b = candidates.get(j);
                for (Capability ca : a.descriptor.getCapabilities())
                    {
                    for (Capability cb : b.descriptor.getCapabilities())
                        {
                        String problem = null;
                        if (ca.getId().equals(cb.getId()))
                            {
                            if (!ca.getPrefix().equals(cb.getPrefix()))
                                { problem = "capability "+ca.getId()+" is declared with different prefixes ("+a.id()+": "+ca.getPrefix()+", "+b.id()+": "+cb.getPrefix()+")"; }
                            }
                        else if (prefixesOverlap(ca.getPrefix(), cb.getPrefix()))
                            { problem = "the feature prefixes of capabilities "+ca+" ("+a.id()+") and "+cb+" ("+b.id()+") overlap"; }
                        if (problem != null)
                            {
                            refuse(reasons, a.id(), problem);
                            refuse(reasons, b.id(), problem);
                            }
                        }
                    }
                }
            }
        }

    private static void checkDefinitionsBetweenModules(List<ModuleLoader.LoadedModule> candidates, Map<String, String> reasons)
        {
        Map<String, ConfigFeatureInterface> definitions = new HashMap<>(); // normalized name -> first definition
        Map<String, String>                 owners      = new HashMap<>(); // normalized name -> first owner
        for (ModuleLoader.LoadedModule m : candidates)
            {
            for (ConfigFeatureInterface f : m.descriptor.getFeatures())
                {
                String key = normalize(f.name());
                ConfigFeatureInterface first = definitions.get(key);
                if (first == null)
                    {
                    definitions.put(key, f);
                    owners.put(key, m.id());
                    continue;
                    }
                String difference = differenceBetween(first, f);
                if (difference != null)
                    {
                    String problem = "modules "+owners.get(key)+" and "+m.id()+" define feature "+f.name()+" differently ("+difference+")";
                    refuse(reasons, owners.get(key), problem);
                    refuse(reasons, m.id(), problem);
                    }
                }
            }
        Map<String, String> aliasTargets = new HashMap<>(); // normalized alias -> target name
        Map<String, String> aliasOwners  = new HashMap<>();
        for (ModuleLoader.LoadedModule m : candidates)
            {
            for (Map.Entry<String, ConfigFeatureInterface> a : m.descriptor.getDeprecatedAliases().entrySet())
                {
                String key = normalize(a.getKey());
                if (definitions.containsKey(key))
                    {
                    String problem = "deprecated alias "+a.getKey()+" of module "+m.id()+" is a feature name of module "+owners.get(key);
                    refuse(reasons, m.id(), problem);
                    refuse(reasons, owners.get(key), problem);
                    continue;
                    }
                String target = a.getValue().name();
                String firstTarget = aliasTargets.putIfAbsent(key, target);
                if (firstTarget == null)
                    {
                    aliasOwners.put(key, m.id());
                    }
                else if (!normalize(firstTarget).equals(normalize(target)))
                    {
                    String problem = "deprecated alias "+a.getKey()+" points to "+firstTarget+" in module "+aliasOwners.get(key)+" and to "+target+" in module "+m.id();
                    refuse(reasons, aliasOwners.get(key), problem);
                    refuse(reasons, m.id(), problem);
                    }
                }
            }
        }

    /**
     * whether two definitions of the same name differ: value type, default (numbers by value), setting level,
     * setting override.
     *
     * @return a description of the first difference, or null if identical
     */
    static String differenceBetween(ConfigFeatureInterface a, ConfigFeatureInterface b)
        {
        if (a.getValueType() != b.getValueType())
            { return "value type "+a.getValueType()+" vs "+b.getValueType(); }
        if (!defaultsEqual(a.getDefaultValue(), b.getDefaultValue()))
            { return "default value "+a.getDefaultValue()+" vs "+b.getDefaultValue(); }
        if (a.getSettingLevel() != b.getSettingLevel())
            { return "setting level "+a.getSettingLevel()+" vs "+b.getSettingLevel(); }
        if (a.getSettingOverride() != b.getSettingOverride())
            { return "setting override "+a.getSettingOverride()+" vs "+b.getSettingOverride(); }
        return null;
        }

    private static boolean defaultsEqual(Object a, Object b)
        {
        if ((a instanceof Number) && (b instanceof Number))
            {
            try
                { return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0; }
            catch (NumberFormatException e) // NaN, infinity
                { return a.equals(b); }
            }
        return Objects.equals(a, b);
        }

    private static boolean prefixesOverlap(String p1, String p2)
        {
        return p1.startsWith(p2) || p2.startsWith(p1);
        }

    private static Capability prefixOf(String featureName, List<Capability> caps)
        {
        for (Capability c : caps)
            {
            if (featureName.startsWith(c.getPrefix()))
                { return c; }
            }
        return null;
        }

    private static boolean isCoreName(String name, Set<String> coreNames)
        {
        String n = normalize(name);
        for (String core : coreNames)
            {
            if (normalize(core).equals(n))
                { return true; }
            }
        return false;
        }

    /** as {@link ConfigFeatureRegistry} compares names: case and underscores do not count. */
    private static String normalize(String name)
        {
        return name.toUpperCase(Locale.ROOT).replace("_", "");
        }

    private static void refuse(Map<String, String> reasons, String moduleID, String reason)
        {
        reasons.putIfAbsent(moduleID, reason);
        }

    private void warnOnce(String message)
        {
        if (reported.add(message))
            { warnings.add(message); }
        }
}
//___EOF___
