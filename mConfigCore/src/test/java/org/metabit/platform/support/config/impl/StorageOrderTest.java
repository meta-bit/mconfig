package org.metabit.platform.support.config.impl;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.*;
import org.metabit.platform.support.config.spi.ConfigStorageLocations;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MLIB-169: storage rank within a scope by category (core's table, not ordinal), ties by String.compareTo, an
 * explicit STORAGE_TYPE_PRIORITIES first.
 */
class StorageOrderTest
{
    private static final Map<String, StorageCategory> CATEGORIES = new HashMap<>();
    static
        {
        CATEGORIES.put("RAM-RUNTIME", StorageCategory.IN_MEMORY);
        CATEGORIES.put("envvar", StorageCategory.DEPLOYMENT);
        CATEGORIES.put("kubernetes", StorageCategory.DEPLOYMENT);
        CATEGORIES.put("kubernetes-fabric8", StorageCategory.DEPLOYMENT);
        CATEGORIES.put("vault", StorageCategory.SECRET_STORE_SHARED);
        CATEGORIES.put("keychain", StorageCategory.SECRET_STORE_LOCAL);
        CATEGORIES.put("files", StorageCategory.LOCAL);
        CATEGORIES.put("zookeeper", StorageCategory.SHARED);
        CATEGORIES.put("JAR", StorageCategory.BUNDLED);
        }

    @Test
    void tableCoversEveryCategoryWithDistinctRanks()
        {
        assertEquals(EnumSet.allOf(StorageCategory.class), StorageOrder.CATEGORY_RANK.keySet());
        assertEquals(StorageCategory.values().length, new HashSet<>(StorageOrder.CATEGORY_RANK.values()).size());
        }

    @Test
    void categoriesRankInTheDecidedOrder()
        {
        StorageOrder order = new StorageOrder(CATEGORIES, null);
        assertEquals(Arrays.asList("RAM-RUNTIME", "keychain", "vault", "envvar", "kubernetes", "kubernetes-fabric8", "files", "zookeeper", "JAR"),
                order.sorted(Arrays.asList("JAR", "zookeeper", "files", "vault", "kubernetes-fabric8", "kubernetes", "envvar", "keychain", "RAM-RUNTIME")));
        }

    /** decided 2026-11-28: a component built for secrets takes precedence for secrets; the local store above the shared one. */
    @Test
    void secretStoresRankAboveDeployment()
        {
        StorageOrder order = new StorageOrder(CATEGORIES, null);
        assertTrue(order.compare("vault", "envvar") < 0);
        assertTrue(order.compare("keychain", "vault") < 0);
        }

    /** ties: character codes, case-sensitive, locale-independent; a prefix ranks above the longer ID. */
    @Test
    void tiesFollowStringCompareToInEveryLocale()
        {
        Locale saved = Locale.getDefault();
        try
            {
            Locale.setDefault(new Locale("tr", "TR")); // dotless i: toLowerCase()/Collator would differ
            Map<String, StorageCategory> local = new HashMap<>();
            for (String id : Arrays.asList("files", "Files", "IFILES", "ifiles", "files-2", "files_x", "files9"))
                { local.put(id, StorageCategory.LOCAL); }
            StorageOrder order = new StorageOrder(local, null);
            assertEquals(Arrays.asList("Files", "IFILES", "files", "files-2", "files9", "files_x", "ifiles"),
                    order.sorted(local.keySet()));
            assertTrue(order.compare("kubernetes", "kubernetes-fabric8") < 0, "a prefix ranks above the longer ID");
            }
        finally
            {
            Locale.setDefault(saved);
            }
        }

    @Test
    void unknownCategoryRanksBelowAllCategories()
        {
        StorageOrder order = new StorageOrder(CATEGORIES, null);
        assertTrue(order.compare("JAR", "a-storage-without-descriptor") < 0);
        assertNull(order.categoryOf("a-storage-without-descriptor"));
        }

    @Test
    void explicitListWinsAndTheRestFollowInCategoryOrder()
        {
        StorageOrder order = new StorageOrder(CATEGORIES, Arrays.asList("JAR", "vault"));
        assertEquals(Arrays.asList("JAR", "vault", "RAM-RUNTIME", "envvar", "files"),
                order.sorted(Arrays.asList("files", "envvar", "vault", "RAM-RUNTIME", "JAR")));
        StorageOrder families = new StorageOrder(CATEGORIES, Collections.singletonList("kubernetes"));
        assertTrue(families.compare("kubernetes-fabric8", "envvar") < 0, "an entry covers the IDs it prefixes up to '-'");
        }

    /**
     * the default of STORAGE_TYPE_PRIORITIES is the category order of mConfig's own storages, as their descriptors
     * declare them. Reads the descriptors' source, as core has none of their classes.
     */
    @Test
    void defaultPrioritiesEqualTheCategoryOrderOfTheFirstPartyStorages() throws IOException
        {
        Path repoRoot = Paths.get("..").toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isDirectory(repoRoot.resolve("mConfigCore/src/main/java")), "not run inside the mConfig source tree");
        Map<String, StorageCategory> declared = declaredStorageCategories(repoRoot);
        assertTrue(declared.containsKey("kubernetes-mounts") && declared.containsKey("vault") && declared.containsKey("RAM-SESSION"), declared.toString());

        List<String> expected = new ArrayList<>();
        for (String id : new StorageOrder(declared, null).sorted(declared.keySet()))
            {
            String entry = id.startsWith("RAM-") ? "RAM" : id;  // one family entry covers both RAM storages
            if (!"defaults".equals(entry) && !expected.contains(entry)) // core's defaults are always allowed, never listed
                { expected.add(entry); }
            }
        @SuppressWarnings("unchecked")
        List<String> defaults = (List<String>) ConfigFeature.STORAGE_TYPE_PRIORITIES.getDefaultValue();
        assertEquals(expected, defaults);
        }

    // ---- in build() ----------------------------------------------------------------------------------------

    /** a secret store's value beats a deployment value in the same scope; an explicit list turns that round. */
    @Test
    void searchListWithinAScopeFollowsTheOrder() throws Exception
        {
        List<String> byDefault = sessionOrder(null);
        assertTrue(byDefault.indexOf("sot-vault") > byDefault.indexOf("sot-env"), "later in the search list ranks higher: "+byDefault);

        List<String> explicit = sessionOrder(Collections.singletonList("sot-env"));
        assertTrue(explicit.indexOf("sot-env") > explicit.indexOf("sot-vault"), "the explicit list wins: "+explicit);
        }

    /**
     * MLIB-169, A: a source added with addSource() goes to its rank, not to the end of its scope. Before, a file
     * location added in SESSION ranked above the environment variables there.
     */
    @Test
    void addedSourceGoesToItsRankInBuild() throws Exception
        {
        List<String> ids = sessionOrder(null, SourceSpec.of(ConfigScope.SESSION, StorageInstanceSpec.builder("sot-local").build(), "added"));
        assertTrue(ids.indexOf("sot-local") < ids.indexOf("sot-env"), "LOCAL ranks below DEPLOYMENT, also when added later: "+ids);
        }

    private static List<String> sessionOrder(List<String> priorities) throws Exception
        {
        return sessionOrder(priorities, null);
        }

    private static List<String> sessionOrder(List<String> priorities, SourceSpec added) throws Exception
        {
        DefaultConfigFactoryBuilder b = new DefaultConfigFactoryBuilder("ACME", "storageOrderApp");
        b.setTestMode(true);
        if (priorities != null)
            { b.setFeature(ConfigFeature.STORAGE_TYPE_PRIORITIES, priorities); }
        b.additionalModulesForTest.add(()->ConfigModuleDescriptor.builder("sot-test")
                .storage("sot-vault", StorageCategory.SECRET_STORE_SHARED, ()->provider("sot-vault", ()->sessionStorage("sot-vault")))
                .storage("sot-env", StorageCategory.DEPLOYMENT, ()->provider("sot-env", ()->sessionStorage("sot-env")))
                .storage("sot-local", StorageCategory.LOCAL, ()->provider("sot-local", ()->storageWithoutLocations("sot-local")))
                .build());
        if (added != null)
            { b.addSource(added); }
        try (ConfigFactory factory = b.build())
            {
            Field f = DefaultConfigFactory.class.getDeclaredField("ctx");
            f.setAccessible(true);
            ConfigFactoryInstanceContext ctx = (ConfigFactoryInstanceContext) f.get(factory);
            List<String> ids = new ArrayList<>();
            for (ConfigStorageLocation l : ctx.getSearchList().getEntries())
                {
                if (l.getScope() == ConfigScope.SESSION)
                    { ids.add(l.getStorage().getProviderID()); }
                }
            return ids;
            }
        }

    private static ConfigStorageProvider provider(String id, java.util.function.Supplier<ConfigStorageInstance> instance)
        { return new org.metabit.platform.support.config.spi.SingleInstanceStorageProvider(id, "storage "+id, instance); }

    /** a storage that has no default location and reads nothing; its ID has the LOCAL category. */
    private static ConfigStorageInstance storageWithoutLocations(String id)
        {
        return (ConfigStorageInstance) Proxy.newProxyInstance(ConfigStorageInstance.class.getClassLoader(),
                new Class<?>[]{ConfigStorageInstance.class}, (p, method, args)->
                    {
                    switch (method.getName())
                        {
                        case "getProviderID":
                        case "getInstanceID": return id;
                        case "getDefaultLocations":
                        case "getPostInitLocations": return Collections.emptyList();
                        case "init": return Boolean.TRUE;
                        case "hashCode": return System.identityHashCode(p);
                        case "equals": return p == args[0];
                        case "toString": return "storage "+id;
                        default: break;
                        }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        }

    /** a storage with one SESSION default location that reads nothing. */
    private static ConfigStorageInstance sessionStorage(String id)
        {
        ConfigStorageInstance[] self = new ConfigStorageInstance[1];
        self[0] = (ConfigStorageInstance) Proxy.newProxyInstance(ConfigStorageInstance.class.getClassLoader(),
                new Class<?>[]{ConfigStorageInstance.class}, (p, method, args)->
                    {
                    switch (method.getName())
                        {
                        case "getProviderID":
                        case "getInstanceID": return id;
                        case "init": return Boolean.TRUE;
                        case "getDefaultLocations": return Collections.singletonList(ConfigStorageLocations.of(ConfigScope.SESSION, self[0], null, id));
                        case "getPostInitLocations": return Collections.emptyList();
                        case "hashCode": return System.identityHashCode(p);
                        case "equals": return p == args[0];
                        case "toString": return "storage "+id;
                        default: break;
                        }
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class) return Boolean.FALSE;
                    if (rt == int.class) return 0;
                    return null;
                    });
        return self[0];
        }

    private static final Pattern STORAGE_DECL = Pattern.compile("\\.storage\\(\\s*(?:\"([^\"]+)\"|([\\w.]+))\\s*,\\s*StorageCategory\\.(\\w+)");

    /** storage ID -> category, from every {@code .storage(id, StorageCategory.X, ...)} in the modules' main sources. */
    private static Map<String, StorageCategory> declaredStorageCategories(Path repoRoot) throws IOException
        {
        Map<String, StorageCategory> result = new HashMap<>();
        try (Stream<Path> files = Files.walk(repoRoot, 30))
            {
            for (Path p : (Iterable<Path>) files.filter(x->x.toString().endsWith("Module.java") && x.toString().contains("/src/main/java/")
                    && !x.toString().contains("/target/") && !x.toString().contains("/examples/"))::iterator)
                {
                String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                Matcher m = STORAGE_DECL.matcher(text);
                while (m.find())
                    {
                    String id = (m.group(1) != null) ? m.group(1) : constantValue(p.getParent(), m.group(2));
                    result.put(id, StorageCategory.valueOf(m.group(3)));
                    }
                }
            }
        return result;
        }

    /** the value of a String constant {@code NAME = "value"} in a source file of the same package. */
    private static String constantValue(Path packageDir, String reference) throws IOException
        {
        String name = reference.substring(reference.lastIndexOf('.')+1);
        Pattern p = Pattern.compile("\\b"+Pattern.quote(name)+"\\s*=\\s*\"([^\"]+)\"");
        try (Stream<Path> files = Files.list(packageDir))
            {
            for (Path f : (Iterable<Path>) files::iterator)
                {
                Matcher m = p.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                if (m.find())
                    { return m.group(1); }
                }
            }
        fail("constant "+reference+" not found in "+packageDir);
        return null;
        }
}
//___EOF___
