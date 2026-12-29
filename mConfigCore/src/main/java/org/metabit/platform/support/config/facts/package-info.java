/**
 * Detection of what mConfig finds out about its environment, the source of its facts ({@code ConfigFacts}); since
 * 0.9.2, in one place (MLIB-159): the operating system ({@link org.metabit.platform.support.config.facts.PlatformDetection},
 * {@link org.metabit.platform.support.config.facts.OperatingSystem}), the host
 * ({@link org.metabit.platform.support.config.facts.HostDetection}), the user
 * ({@link org.metabit.platform.support.config.facts.UserDetection}) and how the program was started
 * ({@link org.metabit.platform.support.config.facts.LaunchDetection}). The package
 * {@code org.metabit.platform.support.osdetection} is deprecated and forwards here until 0.9.10.
 * <p>
 * The classes work on their own, without building mConfig, and read through a replaceable {@code Environment}.
 * Applications read the facts through {@code ConfigFactory.getFacts()}, modules through their context's
 * {@code getFacts()}: code, the component file or a module may have given a better value than detection.
 * <p>
 * API stability: <b>evolving</b>. May change in a 0.9.x release, with notice (CHANGELOG, migration guide); planned
 * to be frozen at 1.0.
 */
package org.metabit.platform.support.config.facts;
//___EOF___
