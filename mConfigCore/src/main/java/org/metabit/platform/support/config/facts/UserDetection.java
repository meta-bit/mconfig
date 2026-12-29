/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.facts;

/**
 * the user ID the program runs under (not necessarily the person using it), from {@code user.name}. The source of the
 * fact {@code user}; since 0.9.2 (before: internal).
 * <p>
 * Usable on its own, without building mConfig: {@code UserDetection.userName()}. Tests pass their own
 * {@link Environment}. Detection never throws; what cannot be determined is null.
 */
public final class UserDetection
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

    private UserDetection() { }

    /** @return the running JVM as environment */
    public static Environment system()
        { return SYSTEM; }

    /** @return the user name of the running JVM; null if not known (minimal environments may lack it) */
    public static String userName()
        { return userName(SYSTEM); }

    /**
     * @param env what to read
     * @return the user name, trimmed; null if missing or blank
     */
    public static String userName(Environment env)
        {
        String name = env.property("user.name");
        if (name == null)
            { return null; }
        String trimmed = name.trim();
        return trimmed.isEmpty() ? null : trimmed;
        }
}
//___EOF___
