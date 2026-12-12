package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigException;
import org.metabit.platform.support.config.ModuleReport;
import org.metabit.platform.support.config.interfaces.ConfigFormatInterface;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.Contribution;
import org.metabit.platform.support.config.interfaces.ConfigModuleDescriptor.ContributionKind;
import org.metabit.platform.support.config.interfaces.ConfigSecretsProvider;
import org.metabit.platform.support.config.interfaces.ConfigStorageProvider;
import org.metabit.platform.support.config.spi.ConfigEventBuilder;
import org.metabit.platform.support.config.spi.LogSafe;

import java.util.*;

/**
 * creates the contributions of the accepted modules for one factory, each under its own guard (tolerant loading,
 * MLIB-169; {@code library_development.md} 2.2.2).
 * <p>
 * A contribution of another module that can't be created ({@link LinkageError}: wrong Java version, missing
 * dependency; or a {@link RuntimeException} from its supplier), or whose ID differs from the declared one, is
 * refused alone: a WARNING with the cause chain, a {@code SOURCE_UNAVAILABLE} event with detail code
 * {@value #DETAIL_CODE}, and a refused {@link ModuleReport.Decision}. Core's own contributions are required: any failure
 * there fails {@code build()} with {@code JAVA_SERVICE_CONFIGURATION_ERROR}.
 * <p>
 * The same class under the same ID from two modules is used once. Two different classes contributing the same storage or format
 * ID are both refused, as neither can be preferred on good grounds.
 * <p>
 * Internal implementation class.
 */
final class ContributionLoader
{
    static final String DETAIL_CODE = "CONTRIBUTION_UNAVAILABLE";

    /** a created contribution, with where it came from. */
    static final class Created<T>
    {
        final String          moduleID;
        final Contribution<?> contribution;
        final T               instance;

        Created(String moduleID, Contribution<?> contribution, T instance)
            {
            this.moduleID = moduleID;
            this.contribution = contribution;
            this.instance = instance;
            }
    }

    private final List<String>          warnings = new ArrayList<>();
    private final List<ConfigEvent>     events   = new ArrayList<>();
    private final List<ModuleReport.Decision> records  = new ArrayList<>();

    /**
     * create the contributions of one kind.
     *
     * @param modules the accepted modules, in load order
     * @param kind    the kind of contribution
     * @param type    its interface
     * @param <T>     its interface
     * @return the created contributions, in module and declaration order
     * @throws ConfigException (JAVA_SERVICE_CONFIGURATION_ERROR) if one of core's own contributions fails
     */
    <T> List<Created<T>> create(Collection<ModuleLoader.LoadedModule> modules, ContributionKind kind, Class<T> type)
            throws ConfigException
        {
        List<Created<T>> result = new ArrayList<>();
        Map<String, String> classOwners = new HashMap<>(); // "class#id" -> module ID
        Map<String, Created<T>> byID = new HashMap<>();
        Set<String> clashingIDs = new HashSet<>();
        for (ModuleLoader.LoadedModule m : modules)
            {
            boolean core = isCore(m);
            for (Contribution<?> c : m.descriptor.getContributions(kind))
                {
                Object created;
                try
                    {
                    created = c.getSupplier().get();
                    if (created == null)
                        { throw new IllegalStateException("the supplier returned null"); }
                    if (!type.isInstance(created))
                        { throw new IllegalStateException("the supplier returned a "+created.getClass().getName()+", not a "+type.getSimpleName()); }
                    }
                catch (RuntimeException | LinkageError e)
                    {
                    refuse(m, c, core, "it could not be created: "+causeChain(e));
                    continue;
                    }
                String actualID = actualID(kind, created);
                if ((actualID != null) && !actualID.equals(c.getId()))
                    {
                    refuse(m, c, core, "the created "+kindName(kind)+" reports the ID "+LogSafe.text(actualID)+", not the declared one");
                    continue;
                    }
                // the same class under the same ID from another module: the same contribution, seen twice. One class under
                // several IDs is legitimate (a parameterized storage such as MountedDirectoryStorage).
                String classOwner = classOwners.putIfAbsent(implementationClass(created).getName()+"#"+c.getId(), m.id());
                if ((classOwner != null) && !classOwner.equals(m.id()))
                    {
                    warnings.add("mConfig module "+m.id()+": "+kindName(kind)+" "+c.getId()+" ("+implementationClass(created).getName()+") is also contributed by module "
                            +classOwner+"; it is used once.");
                    records.add(new ModuleReport.Decision(m.id(), kind, c.getId(), false, "the same class is contributed by module "+classOwner));
                    continue;
                    }
                Created<T> entry = new Created<>(m.id(), c, type.cast(created));
                if (hasUniqueIDs(kind))
                    {
                    if (clashingIDs.contains(c.getId()))
                        {
                        records.add(new ModuleReport.Decision(m.id(), kind, c.getId(), false, "the ID is contributed by several modules"));
                        continue;
                        }
                    Created<T> first = byID.get(c.getId());
                    if (first != null)
                        {
                        clashingIDs.add(c.getId());
                        result.remove(first);
                        removeAcceptedRecord(first);
                        String message = "mConfig modules "+first.moduleID+" and "+m.id()+" both contribute "+kindName(kind)+" "+c.getId()
                                +" with different classes; neither is used. Set DISABLED_MODULE_IDS to one of them, or remove one from the class path.";
                        warnings.add(message);
                        records.add(new ModuleReport.Decision(first.moduleID, kind, c.getId(), false, "the ID is also contributed by module "+m.id()));
                        records.add(new ModuleReport.Decision(m.id(), kind, c.getId(), false, "the ID is also contributed by module "+first.moduleID));
                        events.add(event(m.id(), kind, c.getId(), message));
                        if (isCoreModuleID(first.moduleID))
                            { throw new ConfigException(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR, message); }
                        continue;
                        }
                    byID.put(c.getId(), entry);
                    }
                result.add(entry);
                records.add(new ModuleReport.Decision(m.id(), kind, c.getId(), true, null));
                }
            }
        return result;
        }

    /** record a decision taken outside this class (test(), allow list, DISABLED_MODULE_IDS). */
    void record(String moduleID, ContributionKind kind, String contributionID, boolean accepted, String reason)
        {
        if (!accepted)
            { removeAcceptedRecord(moduleID, kind, contributionID); }
        records.add(new ModuleReport.Decision(moduleID, kind, contributionID, accepted, reason));
        }

    /** @return warnings not yet handed out; the list is cleared */
    List<String> drainWarnings()
        {
        List<String> copy = new ArrayList<>(warnings);
        warnings.clear();
        return copy;
        }

    /** @return events not yet handed out; the list is cleared */
    List<ConfigEvent> drainEvents()
        {
        List<ConfigEvent> copy = new ArrayList<>(events);
        events.clear();
        return copy;
        }

    /** @return all selection records so far */
    List<ModuleReport.Decision> getRecords() { return Collections.unmodifiableList(records); }

    // ---------------------------------------------------------------------------------------------------------

    static boolean isCore(ModuleLoader.LoadedModule m)
        {
        return CoreModule.class.getName().equals(m.className);
        }

    private static boolean isCoreModuleID(String moduleID)
        {
        return CoreModule.MODULE_ID.equals(moduleID);
        }

    private void refuse(ModuleLoader.LoadedModule m, Contribution<?> c, boolean core, String reason)
            throws ConfigException
        {
        String message = "mConfig module "+m.id()+": "+kindName(c.getKind())+" "+c.getId()+" not used: "+reason;
        if (core) // the message carries the cause chain
            { throw new ConfigException(ConfigException.ConfigExceptionReason.JAVA_SERVICE_CONFIGURATION_ERROR, message); }
        warnings.add(message+". The module's other contributions are used as usual.");
        records.add(new ModuleReport.Decision(m.id(), c.getKind(), c.getId(), false, reason));
        events.add(event(m.id(), c.getKind(), c.getId(), message));
        }

    /**
     * refuse a contribution that was created but can't be used (e.g. a secrets provider without the secrets adapter):
     * WARNING, selection record, {@code SOURCE_UNAVAILABLE} event.
     *
     * @param created    the contribution
     * @param detailCode the event's detail code
     * @param reason     why, for the message and the record; no outside text
     */
    void refuseCreated(Created<?> created, String detailCode, String reason)
        {
        String message = "mConfig module "+created.moduleID+": "+kindName(created.contribution.getKind())+" "+created.contribution.getId()+" not used: "+reason;
        warnings.add(message);
        removeAcceptedRecord(created);
        records.add(new ModuleReport.Decision(created.moduleID, created.contribution.getKind(), created.contribution.getId(), false, reason));
        events.add(event(created.moduleID, created.contribution.getKind(), created.contribution.getId(), message, detailCode));
        }

    private static ConfigEvent event(String moduleID, ContributionKind kind, String contributionID, String message)
        {
        return event(moduleID, kind, contributionID, message, DETAIL_CODE);
        }

    private static ConfigEvent event(String moduleID, ContributionKind kind, String contributionID, String message, String detailCode)
        {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("module", moduleID);
        attrs.put("kind", kindName(kind));
        attrs.put("contribution", contributionID);
        return ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                .detailCode(detailCode)
                .message(message)
                .attributes(attrs)
                .remediation(ConfigEvent.Remediation.NONE)
                .build();
        }

    private void removeAcceptedRecord(Created<?> created)
        {
        removeAcceptedRecord(created.moduleID, created.contribution.getKind(), created.contribution.getId());
        }

    private void removeAcceptedRecord(String moduleID, ContributionKind kind, String id)
        {
        records.removeIf(r->r.isAccepted() && moduleID.equals(r.getModuleID()) && (kind == r.getKind()) && id.equals(r.getContributionID()));
        }

    private static boolean hasUniqueIDs(ContributionKind kind)
        {
        return (kind == ContributionKind.STORAGE) || (kind == ContributionKind.FORMAT) || (kind == ContributionKind.SECRETS_PROVIDER);
        }

    private static String actualID(ContributionKind kind, Object created)
        {
        switch (kind)
            {
            case STORAGE: return String.valueOf(((ConfigStorageProvider) created).getStorageID());
            case FORMAT:  return String.valueOf(((ConfigFormatInterface) created).getFormatID());
            case SECRETS_PROVIDER: return String.valueOf(((ConfigSecretsProvider) created).getProviderID());
            default:      return null;
            }
        }

    /** the class that does the work. */
    static Class<?> implementationClass(Object created)
        {
        return created.getClass();
        }

    static String kindName(ContributionKind kind)
        {
        return kind.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        }

    /** the cause chain in one line, outside text escaped: "A: msg <- B: msg". */
    static String causeChain(Throwable t)
        {
        StringBuilder sb = new StringBuilder();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable c = t; (c != null) && seen.add(c); c = c.getCause())
            {
            if (sb.length() > 0)
                { sb.append(" <- "); }
            sb.append(LogSafe.text(String.valueOf(c)));
            }
        return sb.toString();
        }
}
//___EOF___
