package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Encapsulated collection of search locations ({@link ConfigStorageLocation}).
 * <p>
 * Order: scopes from highest to lowest; within a scope, a <b>later</b> entry ranks <b>higher</b>
 * ({@code LayeredConfiguration} puts layers read later in front of earlier ones of the same scope).
 * <p>
 * While the storages initialise, entries are added as they come; the factory then sorts each scope by
 * {@link StorageOrder}. Entries added after that (sources added by the application, locations added by factory
 * hooks) are inserted at their rank within their scope (MLIB-169, A); among entries of equal rank, the one added
 * later ranks higher (B).
 *
 * @version $Id: $Id
 */
public class ConfigSearchList
    {
    private final    List<ConfigStorageLocation> entries = new ArrayList<>();
    private volatile StorageOrder                rankOrder; // null until the factory has sorted the list

    public List<ConfigStorageLocation> getEntries()
        {
        return entries;
        }

    public boolean isEmpty()
        {
        return entries.isEmpty();
        }

    public int size()
        {
        return entries.size();
        }

    /**
     * from now on, insert entries at their rank within their scope (called by the factory after its sort).
     *
     * @param order the rank of storages within a scope
     */
    synchronized void rankLaterInsertions(StorageOrder order)
        {
        this.rankOrder = order;
        }

    /**
     * Inserts an entry at the beginning of its scope's section: it ranks <b>lowest</b> in its scope. Once the list
     * is ranked, lowest among the entries of its rank.
     *
     * @param entry the location to add
     * @param scope the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAtScopeStart(final ConfigStorageLocation entry, final ConfigScope scope)
        {
        int start = firstIndexOfScope(scope);
        if (rankOrder != null)
            {
            // before the first entry of the scope ranking equal or higher
            int end = endOfScope(scope, start);
            for (int i = start; i < end; i++)
                {
                if (rankOrder.compareRank(idOf(entries.get(i)), idOf(entry)) <= 0)
                    {
                    entries.add(i, entry);
                    return;
                    }
                }
            entries.add(end, entry);
            return;
            }
        entries.add(start, entry);
        }

    /**
     * Inserts an entry at the end of its scope's section: it ranks <b>highest</b> in its scope. Once the list is
     * ranked, highest among the entries of its rank: before the first entry ranking strictly higher.
     *
     * @param entry the location to add
     * @param scope the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAtScopeEnd(final ConfigStorageLocation entry, final ConfigScope scope)
        {
        int start = firstIndexOfScope(scope);
        int end = endOfScope(scope, start);
        if (rankOrder != null)
            {
            for (int i = start; i < end; i++)
                {
                if (rankOrder.compareRank(idOf(entries.get(i)), idOf(entry)) < 0)
                    {
                    entries.add(i, entry);
                    return;
                    }
                }
            }
        entries.add(end, entry);
        }

    /**
     * Inserts a storage's own location that became known only after start-up (in {@code postInit()}, e.g. from the
     * module's bootstrap configuration). It ranks like the storage's default locations: by the full storage order,
     * ties included by storage ID, not "later wins" as for added sources ({@link #insertAtScopeEnd}). Among locations of
     * the same storage it goes last, ranking highest of them.
     *
     * @param entry the location to add
     * @param scope the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAsDefault(final ConfigStorageLocation entry, final ConfigScope scope)
        {
        if (rankOrder == null)
            {
            insertAtScopeEnd(entry, scope);
            return;
            }
        int start = firstIndexOfScope(scope);
        int end = endOfScope(scope, start);
        for (int i = start; i < end; i++)
            {
            if (rankOrder.compare(idOf(entries.get(i)), idOf(entry)) < 0)
                {
                entries.add(i, entry);
                return;
                }
            }
        entries.add(end, entry);
        }

    /**
     * the position of a location in this list, for ranking the layers read from it: within a scope, a higher position
     * ranks higher. A layer location (a file, for example) has the position of the search location it was read from.
     *
     * @param location a search location, or a layer location whose parent is one
     * @return the index in this list, or -1 if neither the location nor its parent is listed
     */
    public synchronized int positionOf(final ConfigStorageLocation location)
        {
        if (location == null)
            { return -1; }
        int index = entries.indexOf(location);
        if ((index < 0) && (location.getParent() != null))
            { index = entries.indexOf(location.getParent()); }
        return index;
        }

    /** index of the first entry of the scope, or where it would start: after all entries of higher scopes. */
    private int firstIndexOfScope(ConfigScope scope)
        {
        for (int i = 0; i < entries.size(); i++)
            {
            if (entries.get(i).getScope().ordinal() <= scope.ordinal())
                { return i; }
            }
        return entries.size();
        }

    /** index after the last entry of the scope. */
    private int endOfScope(ConfigScope scope, int start)
        {
        int i = start;
        while ((i < entries.size()) && (entries.get(i).getScope() == scope))
            { i++; }
        return i;
        }

    private static String idOf(ConfigStorageLocation location)
        {
        return (location.getStorage() == null) ? null : location.getStorage().getProviderID();
        }
    }
//___EOF___
