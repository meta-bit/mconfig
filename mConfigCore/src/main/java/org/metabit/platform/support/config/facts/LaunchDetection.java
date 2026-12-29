package org.metabit.platform.support.config.facts;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;

/**
 * how the running program was started: the JAR started, the main class, and whether mConfig runs in the program's
 * own class loader. For modules that place configuration relative to the program (the filesystem module's
 * installation folder, the JAR module's own-entry rule); since 0.9.2.
 * <p>
 * The sources, in this order where both apply:
 * <ul>
 * <li>{@code java.class.path} when it is exactly one {@code .jar}: {@code java -jar} sets it to the JAR (standard);</li>
 * <li>{@code sun.java.command}: the main class or JAR, then the arguments. Set by the {@code java} launcher of
 * OpenJDK-based JDKs (HotSpot, OpenJ9); not a standard property, and missing where a program starts the JVM itself
 * through JNI;</li>
 * <li>without {@code sun.java.command}, the process's own command line ({@link ProcessHandle}), but only if the
 * process is a {@code java} launcher: the JAR after {@code -jar}, else the main class after the launcher's options
 * ({@link #command(String, List)}). A program that embeds the JVM has its own command line, which says nothing about
 * the main class;</li>
 * <li>for a JAR, its manifest: {@code Start-Class} (an executable Spring Boot JAR names the application's class
 * there), else {@code Main-Class}.</li>
 * </ul>
 * Detection never throws; what cannot be determined is null.
 */
public final class LaunchDetection
{
    /** what detection reads; {@link #system()} is the running JVM, tests pass their own */
    public interface Environment
        {
        /**
         * @param name the system property
         * @return its value, or null
         */
        String property(String name);

        /**
         * @param jar a JAR file
         * @return its manifest, or null if it has none or cannot be read
         */
        Manifest manifestOf(Path jar);

        /**
         * the command line of this process as the operating system reports it: the executable, then its arguments
         * ({@code ProcessHandle.current().info()}). Read only where {@code sun.java.command} is missing.
         *
         * @return the executable and the arguments; null if not known (the default)
         */
        default List<String> processCommandLine()
            { return null; }
        }

    /** options of the {@code java} launcher whose value is the next argument (JDK 11 to 25) */
    private static final Set<String> OPTIONS_WITH_VALUE = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "-cp", "-classpath", "--class-path", "-p", "--module-path", "--upgrade-module-path", "--add-modules",
            "--limit-modules", "--add-reads", "--add-exports", "--add-opens", "--patch-module", "--enable-native-access",
            "--source", "-d", "--describe-module")));

    /** file names of the {@code java} launcher, lower case */
    private static final Set<String> JAVA_LAUNCHERS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "java", "java.exe", "javaw", "javaw.exe")));

    /** package of Spring Boot's launcher class loaders (Boot 2: {@code LaunchedURLClassLoader}; 3.2+: {@code launch.LaunchedClassLoader}) */
    public static final String SPRING_BOOT_LOADER_PACKAGE = "org.springframework.boot.loader.";

    /** a main class, optionally {@code module/class}: Java identifiers separated by dots */
    private static final Pattern MAIN_CLASS = Pattern.compile(
            "(?:[\\p{L}_$][\\p{L}\\p{N}_$]*(?:\\.[\\p{L}_$][\\p{L}\\p{N}_$]*)*/)?[\\p{L}_$][\\p{L}\\p{N}_$]*(?:\\.[\\p{L}_$][\\p{L}\\p{N}_$]*)*");

    private static final Environment SYSTEM = new Environment()
        {
        @Override
        public String property(String name)
            {
            try { return System.getProperty(name); }
            catch (SecurityException e) { return null; }
            }

        @Override
        public Manifest manifestOf(Path jar)
            {
            try (JarFile file = new JarFile(jar.toFile()))
                { return file.getManifest(); }
            catch (IOException|SecurityException e)
                { return null; }
            }

        @Override
        public List<String> processCommandLine()
            {
            try
                { return OwnProcess.commandLine(); }
            catch (LinkageError|SecurityException|UnsupportedOperationException e) // Android has no ProcessHandle
                { return null; }
            }
        };

    /** the only place that names {@link ProcessHandle}, so a runtime without it fails here, caught, not earlier */
    private static final class OwnProcess
        {
        static List<String> commandLine()
            {
            ProcessHandle.Info info = ProcessHandle.current().info();
            String executable = info.command().orElse(null);
            String[] arguments = info.arguments().orElse(null);
            if ((executable == null) || (arguments == null))
                { return null; }
            List<String> result = new ArrayList<>(arguments.length+1);
            result.add(executable);
            result.addAll(Arrays.asList(arguments));
            return result;
            }
        }

    private LaunchDetection() { }

    /** @return the running JVM as environment */
    public static Environment system()
        { return SYSTEM; }

    /**
     * @param loaderClassName class name of a class loader; may be null
     * @return true for Spring Boot's launcher class loaders, which load an executable Boot JAR's own classes
     */
    public static boolean isSpringBootLoader(String loaderClassName)
        { return (loaderClassName != null) && loaderClassName.startsWith(SPRING_BOOT_LOADER_PACKAGE); }

    /**
     * whether a module's classes run in the program's own class loader: the system class loader, or a Spring Boot
     * launcher class loader. Otherwise they run in a container's or plugin host's loader, whose program is not the
     * one the configuration belongs to.
     *
     * @param moduleLoader the loader that loaded the module; may be null
     * @return true for the program's own loader
     */
    public static boolean isLaunchingLoader(ClassLoader moduleLoader)
        {
        if (moduleLoader == null)
            { return false; }
        try
            { return (moduleLoader == ClassLoader.getSystemClassLoader()) || isSpringBootLoader(moduleLoader.getClass().getName()); }
        catch (SecurityException e)
            { return false; }
        }

    /**
     * the main class of the process: the class named in the command line ({@link #command(Environment)}), or the
     * manifest class of the JAR named there; without a command line, the manifest class of a single-JAR
     * {@code java.class.path}.
     *
     * @param env what to read
     * @return the class name, or null if not known
     */
    public static String mainClass(Environment env)
        {
        String command = command(env);
        if (command != null)
            {
            String jar = leadingJar(command);
            if (jar == null)
                { return mainClassOfCommand(command); }
            return manifestClass(absolute(jar, env.property("user.dir")), env);
            }
        String classPath = env.property("java.class.path");
        String separator = env.property("path.separator");
        if ((classPath != null) && isJarName(classPath) && ((separator == null) || separator.isEmpty() || !classPath.contains(separator)))
            { return manifestClass(absolute(classPath, env.property("user.dir")), env); }
        return null;
        }

    /**
     * the command line in the form of {@code sun.java.command}: the JAR or main class first. See
     * {@link #command(String, List)}.
     *
     * @param env what to read
     * @return the command line, trimmed; null if not known
     */
    public static String command(Environment env)
        { return command(env.property("sun.java.command"), env.processCommandLine()); }

    /**
     * the command line in the form of {@code sun.java.command}: the JAR or main class first.
     * <p>
     * {@code sun.java.command} if it is set. Otherwise, if the process is a {@code java} launcher, the start of that
     * form read from its command line: the JAR after {@code -jar}, the {@code module/class} after {@code -m} /
     * {@code --module}, or the first argument after the launcher's options (the main class), without the
     * program's own arguments. None for an argument file ({@code @file}, whose content is not visible here), for a
     * source file ({@code java Hello.java}), for {@code -jar} with a file not named {@code .jar}, and for a process
     * that is not a {@code java} launcher (a program embedding the JVM, a native image).
     *
     * @param sunJavaCommand     the property {@code sun.java.command}; may be null
     * @param processCommandLine the executable, then its arguments; may be null
     * @return the command line, trimmed; null if not known
     */
    public static String command(String sunJavaCommand, List<String> processCommandLine)
        {
        if ((sunJavaCommand != null) && !sunJavaCommand.trim().isEmpty())
            { return sunJavaCommand.trim(); }
        if ((processCommandLine == null) || processCommandLine.isEmpty() || !isJavaLauncher(processCommandLine.get(0)))
            { return null; }
        for (int i = 1; i < processCommandLine.size(); i++)
            {
            String argument = processCommandLine.get(i);
            if ((argument == null) || argument.startsWith("@"))
                { return null; }
            if ("-jar".equals(argument))
                {
                String jar = valueAfter(processCommandLine, i);
                return isJarName(jar) ? jar : null;
                }
            if ("-m".equals(argument) || "--module".equals(argument))
                { return valueAfter(processCommandLine, i); }
            if (argument.startsWith("--module="))
                { return nonEmpty(argument.substring("--module=".length())); }
            if (OPTIONS_WITH_VALUE.contains(argument))
                {
                i++; // its value
                continue;
                }
            if (argument.startsWith("-"))
                { continue; } // -D…, -X…, -ea, -javaagent:…, --name=value, …
            return argument.endsWith(".java") ? null : nonEmpty(argument);
            }
        return null;
        }

    private static boolean isJavaLauncher(String executable)
        {
        if (executable == null)
            { return false; }
        int cut = Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\'));
        return JAVA_LAUNCHERS.contains(executable.substring(cut+1).toLowerCase(Locale.ROOT));
        }

    private static String valueAfter(List<String> arguments, int i)
        { return (i+1 < arguments.size()) ? nonEmpty(arguments.get(i+1)) : null; }

    private static String nonEmpty(String value)
        { return ((value == null) || value.trim().isEmpty()) ? null : value.trim(); }

    /**
     * @param command a command line as in {@code sun.java.command}, trimmed
     * @return the main class it starts with ({@code module/} prefix removed), or null if it starts with a JAR or no
     * valid class name
     */
    public static String mainClassOfCommand(String command)
        {
        if (leadingJar(command) != null)
            { return null; }
        String first = command.split("\\s+", 2)[0];
        int slash = first.indexOf('/'); // java -m module/class
        return validClassName((slash >= 0) ? first.substring(slash+1) : first);
        }

    /**
     * the {@code .jar} path a command line ({@code sun.java.command}: main class or JAR, then the arguments) starts
     * with, or null if it starts with a main class. A first word ending in {@code .jar} is the JAR. A first word that
     * is a valid class name is the main class. Otherwise the JAR's path contains spaces: it ends at the first
     * {@code .jar} that ends the string or is followed by a space.
     *
     * @param command the command line, trimmed
     * @return the JAR's path as given (possibly relative), or null
     */
    public static String leadingJar(String command)
        {
        String first = command.split("\\s+", 2)[0];
        if (isJarName(first))
            { return first; }
        if (MAIN_CLASS.matcher(first).matches())
            { return null; }
        String lower = command.toLowerCase(Locale.ROOT);
        int from = 0;
        while (true)
            {
            int i = lower.indexOf(".jar", from);
            if (i < 0)
                { return null; }
            int end = i+4;
            if (end == command.length() || Character.isWhitespace(command.charAt(end)))
                { return command.substring(0, end); }
            from = end;
            }
        }

    /**
     * @param name a file name or path
     * @return true if it ends in {@code .jar} (any case)
     */
    public static boolean isJarName(String name)
        { return (name != null) && name.toLowerCase(Locale.ROOT).endsWith(".jar"); }

    /**
     * @param value a path a launcher reported; may be relative
     * @param base  the directory relative paths start from ({@code user.dir}); may be null
     * @return the absolute, normalised path; null if not usable
     */
    public static Path absolute(String value, String base)
        {
        try
            {
            Path p = Paths.get(value);
            if (!p.isAbsolute())
                {
                if ((base == null) || base.isEmpty())
                    { return null; }
                p = Paths.get(base).resolve(p);
                }
            return p.normalize();
            }
        catch (InvalidPathException e)
            { return null; }
        }

    private static String manifestClass(Path jar, Environment env)
        {
        Manifest manifest = (jar == null) ? null : env.manifestOf(jar);
        if (manifest == null)
            { return null; }
        Attributes attributes = manifest.getMainAttributes();
        String start = attributes.getValue("Start-Class"); // an executable Spring Boot JAR: the application's class
        return validClassName(((start != null) && !start.trim().isEmpty()) ? start : attributes.getValue("Main-Class"));
        }

    private static String validClassName(String name)
        {
        if (name == null)
            { return null; }
        String trimmed = name.trim();
        return MAIN_CLASS.matcher(trimmed).matches() ? trimmed : null;
        }
}
//___EOF___
