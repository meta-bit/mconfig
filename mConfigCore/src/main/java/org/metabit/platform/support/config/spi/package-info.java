/**
 * Helper classes for module authors: what storages and formats need besides the interfaces in
 * {@code config.interfaces}. Entry leaves and their metadata, log-safe text, URI fragments, secret redaction,
 * reporting of parse problems and events.
 * <p>
 * Not for applications; they use the {@code config} package.
 * <p>
 * API stability: <b>evolving</b>. May change within 0.9.x, with a deprecation first. Some signatures still name
 * internal types ({@code ConfigFactoryInstanceContext}, {@code LayeredConfiguration}); these are replaced by
 * interfaces before 0.9.0 (MLIB-93 phase B).
 */
package org.metabit.platform.support.config.spi;
//___EOF___
