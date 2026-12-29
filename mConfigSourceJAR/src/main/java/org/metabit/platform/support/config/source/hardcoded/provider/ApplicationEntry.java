package org.metabit.platform.support.config.source.hardcoded.provider;

import org.metabit.platform.support.config.facts.LaunchDetection;

import java.net.URL;

/**
 * the application's own class path entry, as the URL prefix of its resources (module internal, not exported;
 * MLIB-211, {@code JAR_SHARED_LEVEL_APPLICATION_ONLY}).
 * <p>
 * The main class comes from {@link LaunchDetection#mainClass}: the class named on the command line
 * ({@code sun.java.command}, else the {@code java} launcher's own command line), or for a JAR started with
 * {@code java -jar} its manifest's {@code Start-Class} (Spring Boot) or {@code Main-Class}. The class
 * loader's URL of that class file, without the class file's path, is the prefix: {@code jar:file:/opt/shop/shop.jar!/},
 * {@code jar:nested:/opt/shop/shop.jar/!BOOT-INF/classes/!/}, {@code file:/home/dev/shop/target/classes/}. A resource
 * belongs to the application if its URL starts with it. A single ("fat") JAR is one entry, dependencies included.
 * <p>
 * None is found when this module does not run in the program's own class loader
 * ({@link LaunchDetection#isLaunchingLoader}: servlet container, plugin host), or when the main class is unknown or
 * cannot be found.
 */
public final class ApplicationEntry
{
    /** what detection reads; replaced in tests */
    interface Environment extends LaunchDetection.Environment
        {
        /** the class loader that loaded this module */
        ClassLoader moduleLoader();
        }

    private static final Environment SYSTEM = new Environment()
        {
        @Override
        public String property(String name)
            { return LaunchDetection.system().property(name); }

        @Override
        public java.util.jar.Manifest manifestOf(java.nio.file.Path jar)
            { return LaunchDetection.system().manifestOf(jar); }

        @Override
        public java.util.List<String> processCommandLine()
            { return LaunchDetection.system().processCommandLine(); }

        @Override
        public ClassLoader moduleLoader()
            { return ApplicationEntry.class.getClassLoader(); }
        };

    private ApplicationEntry() { }

    /**
     * @param classLoader the loader the factory reads resources with
     * @return the URL prefix of the application's own class path entry; null if none can be identified
     */
    public static String detect(ClassLoader classLoader)
        { return detect(classLoader, SYSTEM); }

    static String detect(ClassLoader classLoader, Environment env)
        {
        if ((classLoader == null) || !LaunchDetection.isLaunchingLoader(env.moduleLoader()))
            { return null; }
        String mainClass = LaunchDetection.mainClass(env);
        if (mainClass == null)
            { return null; }
        String classFile = mainClass.replace('.', '/')+".class";
        URL url = classLoader.getResource(classFile);
        return (url == null) ? null : prefixOf(url.toString(), classFile);
        }

    /**
     * @param resource a resource's URL
     * @param prefix   the application's prefix; may be null
     * @return true if the resource comes from the application's own class path entry
     */
    public static boolean belongsTo(URL resource, String prefix)
        { return (prefix != null) && (resource != null) && resource.toString().startsWith(prefix); }

    /** the URL without the class file's path; null if the URL does not end with it */
    static String prefixOf(String classUrl, String classFile)
        { return classUrl.endsWith(classFile) ? classUrl.substring(0, classUrl.length()-classFile.length()) : null; }
}
//___EOF___
