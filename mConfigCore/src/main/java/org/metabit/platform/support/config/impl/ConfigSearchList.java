package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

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
 * <p>
 * <b>Keyed locations</b> (MLIB-158): a {@link KeyedConfigLocation} is registered like any entry, but readers get
 * {@link #getEntries()}, where it is replaced by its bound locations once the facts are final, and left out before
 * (bootstrap reads during the factory's start never bind to a provisional value). <b>Shared</b>: an entry of a storage
 * whose category is SHARED or SECRET_STORE_SHARED is marked shared when registered (D11c).
 */
public class ConfigSearchList
    {
    /** binds a keyed location. */
    interface KeyedBinder
        {
        /**
         * @param keyed the keyed location
         * @return its bound locations (possibly none), or null while the facts are not final
         */
        List<ConfigStorageLocation> bind(KeyedConfigLocation keyed);
        }

    private final    List<ConfigStorageLocation>       entries = new ArrayList<>(); // as registered, keyed ones included
    private volatile StorageOrder                      rankOrder;  // null until the factory has sorted the list
    private volatile Function<String, StorageCategory> categories; // null: no marking (contexts made by hand)
    private volatile KeyedBinder                       binder;     // null: keyed locations are left out
    private          int                               keyedCount;
    private          List<ConfigStorageLocation>       boundView;  // the readers' view once every keyed entry is bound

    /**
     * the search locations as readers use them: keyed locations replaced by their bound locations, or left out while
     * the facts are not final. Without keyed locations, the list itself.
     *
     * @return the entries in order
     */
    public synchronized List<ConfigStorageLocation> getEntries()
        {
        if (keyedCount == 0)
            { return entries; }
        if (boundView != null)
            { return boundView; }
        List<ConfigStorageLocation> view = new ArrayList<>(entries.size()+keyedCount);
        boolean complete = true;
        KeyedBinder b = binder;
        for (ConfigStorageLocation entry : entries)
            {
            if (!(entry instanceof KeyedConfigLocation))
                {
                view.add(entry);
                continue;
                }
            List<ConfigStorageLocation> bound = (b == null) ? null : b.bind((KeyedConfigLocation) entry);
            if (bound == null)
                { complete = false; }
            else
                { view.addAll(bound); }
            }
        List<ConfigStorageLocation> result = Collections.unmodifiableList(view);
        if (complete)
            { boundView = result; } // facts are fixed for the factory's life: bind once
        return result;
        }

    /** @return the entries as registered, keyed locations unbound; for diagnostics */
    public synchronized List<ConfigStorageLocation> getRegisteredEntries()
        {
        return Collections.unmodifiableList(new ArrayList<>(entries));
        }

    public synchronized boolean isEmpty()
        {
        return entries.isEmpty();
        }

    public synchronized int size()
        {
        return entries.size();
        }

    /** @param binder binds keyed locations; set by the factory's context */
    synchronized void useBinder(KeyedBinder binder)
        {
        this.binder = binder;
        boundView = null;
        }

    /** @param categories the category of a storage ID, for marking shared entries; set with the storage order */
    void useCategories(Function<String, StorageCategory> categories)
        {
        this.categories = categories;
        }

    /**
     * sort the registered entries (the factory's sort by scope and storage order).
     *
     * @param order the order
     */
    synchronized void sort(Comparator<ConfigStorageLocation> order)
        {
        entries.sort(order);
        boundView = null;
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
     * @param location the location to add
     * @param scope    the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAtScopeStart(final ConfigStorageLocation location, final ConfigScope scope)
        {
        ConfigStorageLocation entry = registered(location);
        int start = firstIndexOfScope(scope);
        if (rankOrder != null)
            {
            // before the first entry of the scope ranking equal or higher
            int end = endOfScope(scope, start);
            for (int i = start; i < end; i++)
                {
                if (rankOrder.compareRank(idOf(entries.get(i)), idOf(entry)) <= 0)
                    {
                    add(i, entry);
                    return;
                    }
                }
            add(end, entry);
            return;
            }
        add(start, entry);
        }

    /**
     * Inserts an entry at the end of its scope's section: it ranks <b>highest</b> in its scope. Once the list is
     * ranked, highest among the entries of its rank: before the first entry ranking strictly higher.
     *
     * @param location the location to add
     * @param scope    the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAtScopeEnd(final ConfigStorageLocation location, final ConfigScope scope)
        {
        ConfigStorageLocation entry = registered(location);
        int start = firstIndexOfScope(scope);
        int end = endOfScope(scope, start);
        if (rankOrder != null)
            {
            for (int i = start; i < end; i++)
                {
                if (rankOrder.compareRank(idOf(entries.get(i)), idOf(entry)) < 0)
                    {
                    add(i, entry);
                    return;
                    }
                }
            }
        add(end, entry);
        }

    /**
     * Inserts a storage's own location that became known only after start-up (in {@code postInit()}, e.g. from the
     * module's bootstrap configuration). It ranks like the storage's default locations: by the full storage order,
     * ties included by storage ID, not "later wins" as for added sources ({@link #insertAtScopeEnd}). Among locations of
     * the same storage it goes last, ranking highest of them.
     *
     * @param location the location to add
     * @param scope    the {@link org.metabit.platform.support.config.ConfigScope} of the entry
     */
    public synchronized void insertAsDefault(final ConfigStorageLocation location, final ConfigScope scope)
        {
        if (rankOrder == null)
            {
            insertAtScopeEnd(location, scope);
            return;
            }
        ConfigStorageLocation entry = registered(location);
        int start = firstIndexOfScope(scope);
        int end = endOfScope(scope, start);
        for (int i = start; i < end; i++)
            {
            if (rankOrder.compare(idOf(entries.get(i)), idOf(entry)) < 0)
                {
                add(i, entry);
                return;
                }
            }
        add(end, entry);
        }

    /**
     * the position of a location in this list, for ranking the layers read from it: within a scope, a higher position
     * ranks higher. A layer location (a file, for example) has the position of the search location it was read from.
     *
     * @param location a search location, or a layer location whose parent is one
     * @return the index in {@link #getEntries()}, or -1 if neither the location nor its parent is listed
     */
    public synchronized int positionOf(final ConfigStorageLocation location)
        {
        if (location == null)
            { return -1; }
        List<ConfigStorageLocation> view = getEntries();
        int index = view.indexOf(location);
        if ((index < 0) && (location.getParent() != null))
            { index = view.indexOf(location.getParent()); }
        return index;
        }

    /**
     * the search location a location belongs to: itself if it is one (no parent, or bound from a keyed location),
     * else its parent.
     *
     * @param location a search or layer location
     * @return the search location to read anew when it changed
     */
    static ConfigStorageLocation searchLocationOf(final ConfigStorageLocation location)
        {
        ConfigStorageLocation parent = location.getParent();
        return ((parent == null) || (parent instanceof KeyedConfigLocation)) ? location : parent;
        }

    /** the entry as registered: marked shared if its storage's category is a shared one (D11c) */
    private ConfigStorageLocation registered(final ConfigStorageLocation location)
        {
        Function<String, StorageCategory> c = categories;
        StorageCategory category = (c == null) ? null : c.apply(idOf(location));
        if ((category != StorageCategory.SHARED) && (category != StorageCategory.SECRET_STORE_SHARED))
            { return location; }
        if (location instanceof KeyedConfigLocation)
            { return ((KeyedConfigLocation) location).withShared(); }
        if ((location instanceof ConfigLocationImpl) && (location.getParent() == null))
            { return ((ConfigLocationImpl) location).withShared(); }
        return location;
        }

    private void add(int index, ConfigStorageLocation entry)
        {
        entries.add(index, entry);
        if (entry instanceof KeyedConfigLocation)
            { keyedCount++; }
        boundView = null;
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
