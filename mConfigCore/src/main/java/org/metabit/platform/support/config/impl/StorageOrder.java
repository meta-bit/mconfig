package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.interfaces.StorageCategory;

import java.util.*;

/**
 * the rank of storages within one scope (MLIB-169; {@code library_development.md} 2.2.3).
 * <ol>
 *     <li>an explicitly set {@code STORAGE_TYPE_PRIORITIES}: listed storages first, in list order (an entry also
 *     covers the IDs it prefixes up to a {@code -} or {@code .});</li>
 *     <li>then the storage category, by core's own table {@link #CATEGORY_RANK}; storages without a known category
 *     after all categories;</li>
 *     <li>then the storage ID, ascending by {@link String#compareTo}: character codes, case-sensitive, the same in every
 *     locale. The first ranks higher.</li>
 * </ol>
 * Locations of the same storage keep their order (the sort using this is stable).
 * <p>
 * The category rank comes from the table, <b>never from {@link Enum#ordinal()}</b>: core may add or split categories
 * at any position without modules having to be recompiled (JLS 13.4.26).
 * <p>
 * Internal implementation class.
 */
public final class StorageOrder implements Comparator<String>
{
    /** core's order of the categories, highest first. Every constant must be listed (checked by a test). */
    static final Map<StorageCategory, Integer> CATEGORY_RANK;

    static
        {
        StorageCategory[] order = {
                StorageCategory.IN_MEMORY,
                StorageCategory.SECRET_STORE_LOCAL,
                StorageCategory.SECRET_STORE_SHARED,
                StorageCategory.DEPLOYMENT,
                StorageCategory.LOCAL,
                StorageCategory.SHARED,
                StorageCategory.BUNDLED };
        Map<StorageCategory, Integer> m = new EnumMap<>(StorageCategory.class);
        for (int i = 0; i < order.length; i++)
            { m.put(order[i], i); }
        CATEGORY_RANK = Collections.unmodifiableMap(m);
        }

    private final Map<String, StorageCategory> categories;
    private final List<String>                 explicitPriorities;

    /**
     * @param categories         the category of each storage ID, as declared by the module descriptors
     * @param explicitPriorities the value of {@code STORAGE_TYPE_PRIORITIES} if it was set explicitly, else null
     */
    public StorageOrder(Map<String, StorageCategory> categories, List<String> explicitPriorities)
        {
        this.categories = new HashMap<>(categories);
        this.explicitPriorities = (explicitPriorities == null) ? null : new ArrayList<>(explicitPriorities);
        }

    /** @return the category declared for a storage ID; null if unknown */
    public StorageCategory categoryOf(String storageID)
        {
        return categories.get(storageID);
        }

    /** @return true if an explicitly set {@code STORAGE_TYPE_PRIORITIES} names the storage */
    public boolean isExplicitlyListed(String storageID)
        {
        return (explicitPriorities != null) && (DefaultConfigFactoryBuilder.storagePriorityIndex(storageID, explicitPriorities) >= 0);
        }

    /** negative if {@code a} ranks higher than {@code b} within a scope. */
    @Override
    public int compare(String a, String b)
        {
        int byRank = compareRank(a, b);
        if (byRank != 0)
            { return byRank; }
        return String.valueOf(a).compareTo(String.valueOf(b));
        }

    /**
     * the rank without the tie-break by ID: explicit list, then category. Used for locations added after the start
     * (sources added by the application, by hooks): among equals, the one added later ranks higher (MLIB-169, B).
     *
     * @return negative if {@code a} ranks higher than {@code b}, 0 if they rank equal
     */
    public int compareRank(String a, String b)
        {
        if (explicitPriorities != null)
            {
            int byList = Integer.compare(listIndex(a), listIndex(b));
            if (byList != 0)
                { return byList; }
            }
        return Integer.compare(categoryRank(a), categoryRank(b));
        }

    /**
     * @param storageIDs storage IDs
     * @return the IDs from highest to lowest rank
     */
    public List<String> sorted(Collection<String> storageIDs)
        {
        List<String> list = new ArrayList<>(storageIDs);
        list.sort(this);
        return list;
        }

    private int listIndex(String storageID)
        {
        int i = DefaultConfigFactoryBuilder.storagePriorityIndex(storageID, explicitPriorities);
        return (i < 0) ? Integer.MAX_VALUE : i;
        }

    private int categoryRank(String storageID)
        {
        StorageCategory c = (storageID == null) ? null : categories.get(storageID);
        Integer rank = (c == null) ? null : CATEGORY_RANK.get(c);
        return (rank == null) ? Integer.MAX_VALUE : rank;
        }
}
//___EOF___
