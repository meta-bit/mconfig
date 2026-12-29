/*
 * metabit configuration library - util API
 * (c) metabit 2018-2026, CC-BY-ND 4.0
 *
 * Almost all programs need some configuration. They may come with perfect defaults, they may be given command line
 * parameters on call, but integrating into a larger system usually requires some configuration.
 * Libraries, too, may need some configuration; even if the calling application provides it.
 *
 * The purpose of this library is to provide a generic util facility to read and write configuration data.
 * If what it supplies is sufficient for your purpose, great! And if you should need to do your own parsing, mapping - then
 * it should support you in implementing this, rather than getting in your way.
 *
 * The first goal is to find the configuration for you, with zero configuration if possible.
 * The second part is helping you parse it.
 * The third, optional part is making the access safer, providing defaults, and documentation.
 * -------------------
 *
 * minimal usage example:
 * <code>
 *     Configuration config = ConfigUtil.quickConfig("ourCompanyName", "ourApplicationName", "test2");
 * </code>
 *
 * for a drop-in replacement of an existing java.util.Properties, use the adapters:
 * <code>
 *     Properties props = ConfigUtil.copyPrefixedEntriesToJavaProperties(config, "db.");
 *     Configuration view = ConfigUtil.fromProperties(existingProperties);
 * </code>
 */
/**
 * utility API: quick configuration access and views (properties, overriding, remapped).
 * <p>
 * API stability: <b>evolving</b>. May change in a 0.9.x release, with notice (CHANGELOG, migration guide).
 */
package org.metabit.platform.support.config.util;