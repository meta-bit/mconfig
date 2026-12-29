/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.facts;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * the name of the host (machine, VM, container) the program runs on. The source of the fact {@code host}; since 0.9.2
 * (before: internal).
 * <p>
 * Tries the candidates in order and returns the first usable one. Sources that need no name resolution come first:
 * the Linux kernel's host name, {@code /etc/hostname}, Windows' {@code COMPUTERNAME}; {@link InetAddress#getLocalHost()}
 * is the last resort, since it fails where the host cannot resolve its own name (isolated containers) and may wait for
 * a DNS timeout. Never throws: a candidate that fails is skipped, and if none works, the result is null.
 * <p>
 * Usable on its own, without building mConfig: {@code HostDetection.hostName()}. Tests pass their own
 * {@link Environment}. Within mConfig, read the fact instead: a module (a Kubernetes pod name) or code may have
 * published a better value.
 */
public final class HostDetection
{
    /** DNS limit; anything longer is not a host name */
    private static final int MAX_HOSTNAME_LENGTH = 253;

    /** what detection reads; {@link #system()} is the running machine, tests pass their own */
    public interface Environment
        {
        /**
         * @param file a file
         * @return its first line; null if it does not exist or cannot be read
         */
        String firstLine(Path file);

        /**
         * @param name an environment variable
         * @return its value, or null
         */
        String environmentVariable(String name);

        /** @return the name the host resolves for itself ({@link InetAddress#getLocalHost()}); null if that fails */
        String localHostName();
        }

    private static final Environment SYSTEM = new Environment()
        {
        @Override
        public String firstLine(Path file)
            {
            if (!Files.isRegularFile(file))
                { return null; }
            try
                {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                return lines.isEmpty() ? null : lines.get(0);
                }
            catch (java.io.IOException e)
                { return null; }
            }

        @Override
        public String environmentVariable(String name)
            { return System.getenv(name); } // platform detection, like user.name; not a module setting

        @Override
        public String localHostName()
            {
            try
                { return InetAddress.getLocalHost().getHostName(); }
            catch (java.net.UnknownHostException e)
                { return null; }
            }
        };

    private HostDetection() { }

    /** @return the running machine as environment */
    public static Environment system()
        { return SYSTEM; }

    /** @return the host name of the running machine; null if it cannot be determined */
    public static String hostName()
        { return hostName(SYSTEM); }

    /**
     * @param env what to read
     * @return the host name, trimmed; null if it cannot be determined
     */
    public static String hostName(Environment env)
        {
        List<Supplier<String>> candidates = Arrays.asList(
                ()->env.firstLine(Paths.get("/proc/sys/kernel/hostname")),
                ()->env.firstLine(Paths.get("/etc/hostname")),
                ()->env.environmentVariable("COMPUTERNAME"),
                env::localHostName);
        for (Supplier<String> candidate : candidates)
            {
            try
                {
                String name = candidate.get();
                if (isUsable(name))
                    { return name.trim(); }
                }
            catch (RuntimeException e) // e.g. SecurityException, UncheckedIOException, InvalidPathException
                {
                // try the next candidate
                }
            }
        return null;
        }

    /**
     * whether a name can be a host name: not empty, at most 253 characters, no control characters, no path separators,
     * not {@code .} or {@code ..} (the name keys locations, e.g. {@code hosts/<host>/}).
     *
     * @param name the candidate; may be null
     * @return true if usable
     */
    public static boolean isUsable(String name)
        {
        if (name == null)
            { return false; }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || (trimmed.length() > MAX_HOSTNAME_LENGTH))
            { return false; }
        if (trimmed.equals(".") || trimmed.equals(".."))
            { return false; }
        return trimmed.chars().noneMatch(c->Character.isISOControl(c) || (c == '/') || (c == '\\'));
        }
}
//___EOF___
