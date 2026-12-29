/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.facts;

import java.util.AbstractMap;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * the platform the program runs on: the operating system, from the JVM's system properties. The source of the fact
 * {@code os}; since 0.9.2 (before: {@code org.metabit.platform.support.osdetection.PlatformDetector}, deprecated).
 * <p>
 * Usable on its own, without building mConfig: {@code PlatformDetection.operatingSystem()} needs nothing but this
 * class and {@link OperatingSystem}. Tests pass their own {@link Environment}. Detection never throws; what cannot be
 * determined is {@link OperatingSystem#INVALID}.
 * <p>
 * Within mConfig, read the fact instead ({@code ConfigFactory.getFacts()}, in a module the context's
 * {@code getFacts()}): code or a component file may have asserted it ({@code setFact(ConfigFactKey.OS, …)}).
 */
public final class PlatformDetection
{
    /** what detection reads; {@link #system()} is the running JVM, tests pass their own */
    @FunctionalInterface
    public interface Environment
        {
        /**
         * @param name the system property
         * @return its value, or null
         */
        String property(String name);
        }

    private static final Environment SYSTEM = name->
        {
        try { return System.getProperty(name); }
        catch (SecurityException e) { return null; }
        };

    /**
     * {@code os.name} patterns, lower case, tried in this order; the first match wins (before 0.9.2 a {@code HashMap}, so
     * the order was undefined, and macOS, the BSDs and Solaris matched nothing). OpenJDK reports {@code uname()}'s
     * system name on every Unix except macOS, where it is the constant "Mac OS X"; on Windows a name from its own table.
     * Every pattern is anchored at the start, so one name cannot match inside another ("darwin" contains "win",
     * "minix" contains "nix"); a name not listed is {@link OperatingSystem#INVALID}, never a guess.
     * <p>
     * "Darwin" is deliberately not macOS (since 0.9.2): no current JVM on macOS reports it, but runtimes taking
     * {@code uname()} on iOS did (early RoboVM), so it does not tell the two apart.
     */
    private static final List<Map.Entry<Pattern, OperatingSystem>> OS_NAME_PATTERNS = Arrays.asList(
            entry("win.*", OperatingSystem.WINDOWS),                   // "Windows 11", "Windows Server 2022", "Windows NT (unknown)"
            entry("mac ?os.*", OperatingSystem.MACOS),                 // "Mac OS X" (all Java versions)
            entry("ios.*", OperatingSystem.IOS),                       // "iOS", "iOS Simulator" (Gluon, RoboVM/MobiVM)
            entry("linux.*", OperatingSystem.LINUX),
            entry("freebsd.*", OperatingSystem.FREEBSD),
            entry("openbsd.*", OperatingSystem.OPENBSD),
            entry("netbsd.*", OperatingSystem.NETBSD),
            entry("dragonfly.*", OperatingSystem.DRAGONFLY),           // "DragonFly"
            entry("(?:sunos|solaris).*", OperatingSystem.SOLARIS),     // "SunOS", also illumos (same os.name and os.version)
            entry("aix.*", OperatingSystem.AIX),
            entry("hp-ux.*", OperatingSystem.HP_UX),
            entry("z/os.*", OperatingSystem.Z_OS),
            entry("os/400.*", OperatingSystem.IBM_I),                  // IBM i
            entry("qnx.*", OperatingSystem.QNX),
            entry("haiku.*", OperatingSystem.HAIKU),
            entry(".*android.*", OperatingSystem.ANDROID));

    private static Map.Entry<Pattern, OperatingSystem> entry(String regex, OperatingSystem os)
        { return new AbstractMap.SimpleImmutableEntry<>(Pattern.compile(regex, Pattern.DOTALL), os); }

    private PlatformDetection() { }

    /** @return the running JVM as environment */
    public static Environment system()
        { return SYSTEM; }

    /** @return the operating system of the running JVM; {@link OperatingSystem#INVALID} if none matches */
    public static OperatingSystem operatingSystem()
        { return operatingSystem(SYSTEM); }

    /**
     * @param env what to read: {@code os.name}, {@code java.vm.name}, {@code java.vendor}
     * @return the operating system; {@link OperatingSystem#INVALID} if none matches
     */
    public static OperatingSystem operatingSystem(Environment env)
        { return operatingSystem(env.property("os.name"), env.property("java.vm.name"), env.property("java.vendor")); }

    /**
     * maps the Java system properties to an operating system.
     * Android reports {@code os.name} "Linux"; it is told apart by its VM ("Dalvik", also on ART) or vendor ("The Android
     * Project"), checked first.
     *
     * @param osName   the value of {@code os.name}; may be null
     * @param vmName   the value of {@code java.vm.name}; may be null
     * @param vmVendor the value of {@code java.vendor}; may be null
     * @return the operating system; {@link OperatingSystem#INVALID} if none matches
     */
    public static OperatingSystem operatingSystem(String osName, String vmName, String vmVendor)
        {
        String vm = (vmName == null) ? "" : vmName.toLowerCase(Locale.ROOT);
        String vendor = (vmVendor == null) ? "" : vmVendor.toLowerCase(Locale.ROOT);
        if (vm.contains("dalvik") || vendor.contains("android"))
            { return OperatingSystem.ANDROID; }
        if (osName == null)
            { return OperatingSystem.INVALID; }
        String name = osName.trim().toLowerCase(Locale.ROOT);
        for (Map.Entry<Pattern, OperatingSystem> entry : OS_NAME_PATTERNS)
            {
            if (entry.getKey().matcher(name).matches())
                { return entry.getValue(); }
            }
        return OperatingSystem.INVALID;
        }

    /**
     * the address width of the JVM, from {@code os.arch} (oriented on the output of Unix {@code uname -m}: x86, x86_64,
     * amd64, …).
     *
     * @param env what to read
     * @return 64 or 32; 0 if not known
     */
    public static int addressWidth(Environment env)
        {
        String osArch = env.property("os.arch");
        if (osArch == null)
            { return 0; }
        if (osArch.contains("64"))
            { return 64; }
        if (osArch.contains("i386") || osArch.contains("x86") || osArch.contains("i686"))
            { return 32; }
        return 0;
        }
}
//___EOF___
