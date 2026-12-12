package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * the files storage's own search locations, as the OS-specific helpers produce them, before the factory takes them
 * over ({@code getDefaultLocations()}) and ranks them with all others.
 * <p>
 * Order: scopes from highest to lowest; within a scope, a <b>later</b> entry ranks <b>higher</b>, as in the factory's
 * search list. Replaces the use of core's internal {@code ConfigSearchList} here (MLIB-170, phase C).
 */
public final class SearchLocationList
{
    private final List<ConfigStorageLocation> entries = new ArrayList<>();

    /** @return the entries, highest scope first; the list itself, for the storage to hand over */
    public List<ConfigStorageLocation> getEntries()
        {
        return entries;
        }

    /** @return true if there are none */
    public boolean isEmpty()
        {
        return entries.isEmpty();
        }

    /**
     * add an entry at the start of its scope's section: it ranks <b>lowest</b> in its scope.
     *
     * @param entry the location
     * @param scope its scope
     */
    public void insertAtScopeStart(final ConfigStorageLocation entry, final ConfigScope scope)
        {
        entries.add(firstIndexOfScope(scope), entry);
        }

    /**
     * add an entry at the end of its scope's section: it ranks <b>highest</b> in its scope.
     *
     * @param entry the location
     * @param scope its scope
     */
    public void insertAtScopeEnd(final ConfigStorageLocation entry, final ConfigScope scope)
        {
        int i = firstIndexOfScope(scope);
        while ((i < entries.size()) && (entries.get(i).getScope() == scope))
            { i++; }
        entries.add(i, entry);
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
}
//___EOF___
