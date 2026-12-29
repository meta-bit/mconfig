package org.metabit.platform.support.config.impl.source.filesystem;

import org.metabit.platform.support.config.facts.LaunchDetection;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * the launch folder of the running program: the folder an installation keeps its configuration in, next to the
 * program (APPLICATION scope, "installation/portable root"). Since 0.9.2; before, the folder of mConfig's own
 * filesystem-module JAR was used, which is right for a single ("fat") JAR only.
 * <p>
 * Order:
 * <ol>
 *     <li>mConfig not loaded by the system class loader (a webapp or plugin loader): none. All webapps of a container
 *     would share the container's folder. Spring Boot's launcher class loaders
 *     ({@code org.springframework.boot.loader.*}) count as the application's own: an executable Boot JAR is one
 *     installation, started with {@code java -jar}.</li>
 *     <li>{@code jpackage.app-path} (set by jpackage's launchers): the launcher's folder.</li>
 *     <li>GraalVM native image ({@code org.graalvm.nativeimage.imagecode=runtime}): the executable's folder.</li>
 *     <li>{@code java.class.path} is exactly one {@code .jar} ({@code java -jar}): that JAR's folder.</li>
 *     <li>{@code sun.java.command} (HotSpot, OpenJ9; not standard), else the {@code java} launcher's own command
 *     line ({@code ProcessHandle}; only if the process is {@code java}): a {@code .jar} at its start, or the main
 *     class's JAR. A class folder (IDE, {@code mvn exec}) or a {@code jrt:} code source gives none: the bundled
 *     defaults in a class folder would be read a second time, as APPLICATION, above HOST.</li>
 *     <li>otherwise none; never the library's own folder.</li>
 * </ol>
 * A folder found in steps 4 and 5 that is named exactly {@code lib} stands for its parent ({@code bin/} + {@code lib/}
 * layouts of Gradle's {@code application} plugin and similar launch scripts).
 * <p>
 * All information comes through {@link Environment}, so each case is testable without a real launcher.
 */
final class ApplicationDirectory
{
    /** the folder name that stands for its parent */
    static final String LIB = "lib";

    /** what the detection reads; {@link #SYSTEM} is the running JVM */
    interface Environment
        {
        /** @return the system property, or null */
        String property(String name);

        /** @return true if the filesystem module is loaded by the system class loader */
        boolean loadedBySystemClassLoader();

        /** @return the class name of the loader that loaded the filesystem module, or null */
        String loaderClassName();

        /** @return the code source of the class, loaded without initialising it; null if unknown */
        URI codeSourceOf(String className);

        /** @return the executable of this process, or null */
        String processCommand();

        /** @return the code source of the filesystem module (where 0.9.1 looked), or null */
        URI libraryCodeSource();

        /** @return this process's executable and arguments, read where {@code sun.java.command} is missing; null if not known */
        default java.util.List<String> processCommandLine()
            { return null; }

        Environment SYSTEM = new Environment()
            {
            @Override
            public String property(String name)
                {
                try { return System.getProperty(name); }
                catch (SecurityException e) { return null; }
                }

            @Override
            public boolean loadedBySystemClassLoader()
                {
                try { return FileConfigStorage.class.getClassLoader() == ClassLoader.getSystemClassLoader(); }
                catch (SecurityException e) { return false; }
                }

            @Override
            public String loaderClassName()
                {
                try
                    {
                    ClassLoader loader = FileConfigStorage.class.getClassLoader();
                    return (loader == null) ? null : loader.getClass().getName();
                    }
                catch (SecurityException e) { return null; }
                }

            @Override
            public URI codeSourceOf(String className)
                {
                try
                    {
                    Class<?> c = Class.forName(className, false, ClassLoader.getSystemClassLoader());
                    return codeSource(c);
                    }
                catch (ClassNotFoundException|LinkageError|SecurityException e)
                    { return null; }
                }

            @Override
            public String processCommand()
                {
                try { return ProcessHandle.current().info().command().orElse(null); }
                catch (SecurityException|UnsupportedOperationException e) { return null; }
                }

            @Override
            public URI libraryCodeSource()
                { return codeSource(FileConfigStorage.class); }

            @Override
            public java.util.List<String> processCommandLine()
                { return LaunchDetection.system().processCommandLine(); }

            private URI codeSource(Class<?> c)
                {
                try
                    {
                    java.security.CodeSource cs = c.getProtectionDomain().getCodeSource();
                    return (cs == null || cs.getLocation() == null) ? null : cs.getLocation().toURI();
                    }
                catch (java.net.URISyntaxException|SecurityException e)
                    { return null; }
                }
            };
        }

    /** the outcome: the folder (or null) and how it was found, for the debug line */
    static final class Detected
        {
        final Path   directory;
        final String how;

        Detected(Path directory, String how)
            {
            this.directory = directory;
            this.how = how;
            }
        }

    private ApplicationDirectory() { }

    /**
     * @param env what to read
     * @return the launch folder, or a {@code Detected} with a null directory and the reason
     */
    static Detected detect(Environment env)
        {
        if (!env.loadedBySystemClassLoader() && !LaunchDetection.isSpringBootLoader(env.loaderClassName()))
            { return new Detected(null, "mConfig is not loaded by the system class loader (container or plugin host)"); }

        String jpackage = env.property("jpackage.app-path");
        if (jpackage != null && !jpackage.isEmpty())
            {
            Path launcher = absolute(jpackage, null);
            if (launcher != null && launcher.getParent() != null)
                { return new Detected(launcher.getParent(), "jpackage launcher"); }
            }

        if ("runtime".equals(env.property("org.graalvm.nativeimage.imagecode")))
            {
            String command = env.processCommand();
            Path executable = (command == null) ? null : absolute(command, null);
            if (executable != null && executable.getParent() != null)
                { return new Detected(executable.getParent(), "native executable"); }
            return new Detected(null, "native image without a known executable");
            }

        String userDir = env.property("user.dir");
        String classPath = env.property("java.class.path");
        if (classPath != null && !classPath.isEmpty())
            {
            String separator = env.property("path.separator");
            if (separator == null || separator.isEmpty())
                { separator = File.pathSeparator; }
            if (!classPath.contains(separator) && isJarName(classPath))
                {
                Path jar = absolute(classPath, userDir);
                if (jar != null && jar.getParent() != null)
                    { return new Detected(libRule(jar.getParent()), "the class path's single JAR"); }
                }
            }

        // sun.java.command, else the java launcher's own command line (core's LaunchDetection)
        String command = LaunchDetection.command(env.property("sun.java.command"), env.processCommandLine());
        if (command != null)
            {
            String jarPath = LaunchDetection.leadingJar(command);
            if (jarPath != null)
                {
                Path jar = absolute(jarPath, userDir);
                if (jar != null && jar.getParent() != null)
                    { return new Detected(libRule(jar.getParent()), "the JAR started"); }
                return new Detected(null, "the JAR started has no usable path");
                }
            String mainClass = LaunchDetection.mainClassOfCommand(command);
            if (mainClass == null)
                { return new Detected(null, "no main class"); }
            URI source = env.codeSourceOf(mainClass);
            if (source == null || !"file".equalsIgnoreCase(source.getScheme()))
                { return new Detected(null, "the main class has no file code source (e.g. jrt:)"); }
            Path location;
            try
                { location = Paths.get(source); }
            catch (IllegalArgumentException|java.nio.file.FileSystemNotFoundException|SecurityException e)
                { return new Detected(null, "the main class's code source is not a path"); }
            if (!isJarName(location.toString()))
                { return new Detected(null, "the main class comes from a class folder, not a JAR"); }
            if (location.getParent() == null)
                { return new Detected(null, "the main class's JAR has no folder"); }
            return new Detected(libRule(location.getParent()), "the main class's JAR");
            }
        return new Detected(null, "no launcher, JAR or main class known");
        }

    /**
     * where 0.9.1 looked: the folder of the filesystem module's code source (the folder itself for a class folder).
     *
     * @param env what to read
     * @return that folder, or null
     */
    static Path libraryFolder(Environment env)
        {
        URI source = env.libraryCodeSource();
        if (source == null || !"file".equalsIgnoreCase(source.getScheme()))
            { return null; }
        try
            {
            Path p = Paths.get(source);
            return p.toFile().isDirectory() ? p : p.getParent();
            }
        catch (IllegalArgumentException|java.nio.file.FileSystemNotFoundException|SecurityException e)
            { return null; }
        }

    /** a folder named exactly {@code lib} stands for its parent */
    static Path libRule(Path folder)
        {
        Path name = folder.getFileName();
        if (name != null && LIB.equals(name.toString()) && folder.getParent() != null)
            { return folder.getParent(); }
        return folder;
        }

    // reading the command line and paths: shared with the JAR module (core's LaunchDetection, since 0.9.2)
    private static boolean isJarName(String name)
        { return LaunchDetection.isJarName(name); }

    private static Path absolute(String value, String base)
        { return LaunchDetection.absolute(value, base); }
}
//___EOF___
