/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */

package org.metabit.platform.support.config.interfaces;

import org.metabit.platform.support.config.ConfigFactory;

/**
 * an wrapper for external logging functions.
 * if no service provider for this is found, nothing is logged at all.
 * Created by jw on 2020-04-13, 2021-04-26, 2023-06-13
 * <p>
 * resembling an traditional logging API, so mConfig modules can use some simple logging.
 */
public interface ConfigLoggingInterface
{
/**
 * @return service name to identify the service module by. Stick with ASCII.
 *         <p>
 *         should be static, but java interfacing do not allow static.
 */
String getServiceModuleName(); //

/**
 * @return self-assigned service module priority as integer. The higher the value,
 *         the more this module thinks itself important.
 *         <p>
 *         should be static, but java interfacing do not allow static.
 * <p/>
 * logging levels and numbers mapping
 * 0    off/quiet
 * 1    error
 * 2    warn
 * 3    info
 * 4    debug
 * 5    trace
 *
 * Usually, one wants runtime to run at warn level; sometimes info.
 */
int getServiceModulePriority();

/**
 * @param settings the factory's settings
 */
boolean init(final FactorySettings settings);

/**
 * Called after the ConfigFactory is fully initialized.
 * Allows the logger to refine its configuration (e.g., remote endpoints, tokens)
 * using the fully resolved configuration stack.
 *
 * @param factory the fully functional ConfigFactory instance
 */
default void postInit(final ConfigFactory factory)
    {
    // Default implementation does nothing
    }

void exit();

void error(final String msg);

void error(final String msg, final Throwable t);

void error(final String format, final Object... arguments);

void warn(final String msg);

void warn(final String msg, final Throwable t);

void warn(final String format, final Object... arguments);

void info(final String msg);

void info(final String msg, final Throwable t);

void info(final String format, final Object... arguments);

void debug(final String msg);

void debug(final String msg, final Throwable t);

void debug(final String format, final Object... arguments);

void trace(final String msg);

void trace(final String msg, final Throwable t);

void trace(final String format, final Object... arguments);

boolean isErrorEnabled();

boolean isWarnEnabled();

boolean isInfoEnabled();

boolean isDebugEnabled();

boolean isTraceEnabled();
}
//___EOF___
