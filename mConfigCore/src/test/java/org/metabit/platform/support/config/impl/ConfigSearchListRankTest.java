package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigStorageInstance;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;
import org.metabit.platform.support.config.interfaces.StorageCategory;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.lang.reflect.Proxy;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169, A and B: once the factory has sorted the search list, entries added later (addSource(), factory hooks)
 * go to their rank within their scope, not to the end of it; among equals, the one added later ranks higher.
 * Within a scope, a later entry ranks higher.
 */
class ConfigSearchListRankTest
{
    private static final Map<String, StorageCategory> CATEGORIES = new HashMap<>();
    static
        {
        CATEGORIES.put("envvar", StorageCategory.DEPLOYMENT);
        CATEGORIES.put("files", StorageCategory.LOCAL);
        CATEGORIES.put("vault-a", StorageCategory.SECRET_STORE_SHARED);
        CATEGORIES.put("vault-z", StorageCategory.SECRET_STORE_SHARED);
        }

    /** A: a file location added in SESSION no longer lands on top; it ranks below the environment (LOCAL < DEPLOYMENT). */
    @Test
    void addedLocationGoesToItsRankNotToTheScopeEnd()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("envvar", ConfigScope.SESSION), ConfigScope.SESSION);
        list.insertAtScopeEnd(location("files", ConfigScope.USER), ConfigScope.USER);
        list.rankLaterInsertions(new StorageOrder(CATEGORIES, null));

        list.insertAtScopeEnd(location("files", ConfigScope.SESSION), ConfigScope.SESSION);

        assertEquals(Arrays.asList("SESSION:files", "SESSION:envvar", "USER:files"), names(list), "later in a scope ranks higher");
        }

    /** without ranking (before the factory's sort), the old behaviour: the end of the scope. */
    @Test
    void beforeRankingTheEndOfTheScopeIsUsed()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("envvar", ConfigScope.SESSION), ConfigScope.SESSION);
        list.insertAtScopeEnd(location("files", ConfigScope.SESSION), ConfigScope.SESSION);
        assertEquals(Arrays.asList("SESSION:envvar", "SESSION:files"), names(list));
        }

    /** B: two secret stores the application added keep the order it added them in; the ID does not decide. */
    @Test
    void amongEqualRanksTheLaterAddedRanksHigher()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("envvar", ConfigScope.SESSION), ConfigScope.SESSION);
        list.rankLaterInsertions(new StorageOrder(CATEGORIES, null));

        list.insertAtScopeEnd(location("vault-z", ConfigScope.SESSION), ConfigScope.SESSION); // added first
        list.insertAtScopeEnd(location("vault-a", ConfigScope.SESSION), ConfigScope.SESSION); // added last: ranks highest

        assertEquals(Arrays.asList("SESSION:envvar", "SESSION:vault-z", "SESSION:vault-a"), names(list),
                "secret stores above the environment; vault-a added last ranks highest although vault-z would win by ID");
        }

    @Test
    void explicitPrioritiesAlsoApplyToAddedLocations()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("vault-a", ConfigScope.CLOUD), ConfigScope.CLOUD);
        list.rankLaterInsertions(new StorageOrder(CATEGORIES, Collections.singletonList("files")));

        list.insertAtScopeEnd(location("files", ConfigScope.CLOUD), ConfigScope.CLOUD);
        list.insertAtScopeEnd(location("envvar", ConfigScope.CLOUD), ConfigScope.CLOUD);

        assertEquals(Arrays.asList("CLOUD:envvar", "CLOUD:vault-a", "CLOUD:files"), names(list), "files named first ranks highest");
        }

    /** a storage without a known category (the secrets.* storages until MLIB-170) ranks below all categories. */
    @Test
    void storageWithoutCategoryRanksLowest()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("files", ConfigScope.APPLICATION), ConfigScope.APPLICATION);
        list.rankLaterInsertions(new StorageOrder(CATEGORIES, null));
        list.insertAtScopeEnd(location("secrets.custom", ConfigScope.APPLICATION), ConfigScope.APPLICATION);
        assertEquals(Arrays.asList("APPLICATION:secrets.custom", "APPLICATION:files"), names(list));
        }

    @Test
    void insertAtScopeStartRanksLowestAmongItsRank()
        {
        ConfigSearchList list = new ConfigSearchList();
        list.insertAtScopeEnd(location("files", ConfigScope.SESSION), ConfigScope.SESSION);
        list.insertAtScopeEnd(location("envvar", ConfigScope.SESSION), ConfigScope.SESSION);
        list.rankLaterInsertions(new StorageOrder(CATEGORIES, null));
        list.insertAtScopeStart(location("vault-a", ConfigScope.SESSION), ConfigScope.SESSION);
        assertEquals(Arrays.asList("SESSION:files", "SESSION:envvar", "SESSION:vault-a"), names(list), "still at its category's rank");
        }

    // ---------------------------------------------------------------------------------------------------------

    private static List<String> names(ConfigSearchList list)
        {
        List<String> names = new ArrayList<>();
        for (ConfigStorageLocation l : list.getEntries())
            { names.add(l.getScope()+":"+l.getStorage().getProviderID()); }
        return names;
        }

    private static ConfigStorageLocation location(String storageID, ConfigScope scope)
        {
        ConfigStorageInstance storage = (ConfigStorageInstance) Proxy.newProxyInstance(ConfigStorageInstance.class.getClassLoader(),
                new Class<?>[]{ConfigStorageInstance.class}, (p, method, args)->
                    {
                    switch (method.getName())
                        {
                        case "getProviderID":
                        case "getInstanceID": return storageID;
                        case "hashCode": return System.identityHashCode(p);
                        case "equals": return p == args[0];
                        case "toString": return storageID;
                        default: break;
                        }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        return ConfigStorageLocations.of(scope, storage, null, storageID);
        }
}
//___EOF___
