package org.metabit.platform.support.config.impl.logging;

import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.FactorySettings;

import java.util.ArrayList;
import java.util.List;

/**
 * holds the messages of {@code build()} written before mConfig's logger is chosen, and hands them to that logger
 * once it exists ({@link #replayTo(ConfigLoggingInterface)}).
 * <p>
 * The logger is chosen after the component file and module selection, so both can take part in the choice; the
 * steps before it log here. Every level is enabled: the chosen logger filters on replay. Messages keep their form
 * (plain, with throwable, format and arguments), so each logger formats them its own way.
 * The number of messages is bounded; further ones are counted and reported as one WARNING.
 * <p>
 * Internal implementation class; not a logging contribution.
 */
public final class StartupBufferLogger implements ConfigLoggingInterface
{
    static final int MAX_MESSAGES = 1000;

    private enum Level { ERROR, WARN, INFO, DEBUG, TRACE }

    private static final class Message
    {
        final Level     level;
        final String    text;
        final Throwable throwable;
        final Object[]  arguments; // non-null: text is a format

        Message(Level level, String text, Throwable throwable, Object[] arguments)
            {
            this.level = level;
            this.text = text;
            this.throwable = throwable;
            this.arguments = arguments;
            }
    }

    private final List<Message> messages = new ArrayList<>();
    private       int           dropped  = 0;

    /**
     * hands the messages held so far to a logger, in the order written, and forgets them.
     *
     * @param target the logger chosen for the factory
     */
    public void replayTo(ConfigLoggingInterface target)
        {
        for (Message m : messages)
            { replay(m, target); }
        messages.clear();
        if (dropped > 0)
            {
            target.warn(dropped+" start-up log messages were dropped; only the first "+MAX_MESSAGES+" are kept until the logger is chosen");
            dropped = 0;
            }
        }

    private static void replay(Message m, ConfigLoggingInterface target)
        {
        switch (m.level)
            {
            case ERROR:
                if (m.arguments != null) { target.error(m.text, m.arguments); }
                else if (m.throwable != null) { target.error(m.text, m.throwable); }
                else { target.error(m.text); }
                break;
            case WARN:
                if (m.arguments != null) { target.warn(m.text, m.arguments); }
                else if (m.throwable != null) { target.warn(m.text, m.throwable); }
                else { target.warn(m.text); }
                break;
            case INFO:
                if (m.arguments != null) { target.info(m.text, m.arguments); }
                else if (m.throwable != null) { target.info(m.text, m.throwable); }
                else { target.info(m.text); }
                break;
            case DEBUG:
                if (m.arguments != null) { target.debug(m.text, m.arguments); }
                else if (m.throwable != null) { target.debug(m.text, m.throwable); }
                else { target.debug(m.text); }
                break;
            default:
                if (m.arguments != null) { target.trace(m.text, m.arguments); }
                else if (m.throwable != null) { target.trace(m.text, m.throwable); }
                else { target.trace(m.text); }
                break;
            }
        }

    private void add(Level level, String text, Throwable throwable, Object[] arguments)
        {
        if (messages.size() >= MAX_MESSAGES)
            {
            dropped++;
            return;
            }
        messages.add(new Message(level, text, throwable, arguments));
        }

    @Override public String getServiceModuleName() { return "startup-buffer"; }
    @Override public int getServiceModulePriority() { return 0; }
    @Override public boolean init(FactorySettings settings) { return true; }
    @Override public void exit() { }

    @Override public void error(String msg) { add(Level.ERROR, msg, null, null); }
    @Override public void error(String msg, Throwable t) { add(Level.ERROR, msg, t, null); }
    @Override public void error(String format, Object... arguments) { add(Level.ERROR, format, null, arguments); }

    @Override public void warn(String msg) { add(Level.WARN, msg, null, null); }
    @Override public void warn(String msg, Throwable t) { add(Level.WARN, msg, t, null); }
    @Override public void warn(String format, Object... arguments) { add(Level.WARN, format, null, arguments); }

    @Override public void info(String msg) { add(Level.INFO, msg, null, null); }
    @Override public void info(String msg, Throwable t) { add(Level.INFO, msg, t, null); }
    @Override public void info(String format, Object... arguments) { add(Level.INFO, format, null, arguments); }

    @Override public void debug(String msg) { add(Level.DEBUG, msg, null, null); }
    @Override public void debug(String msg, Throwable t) { add(Level.DEBUG, msg, t, null); }
    @Override public void debug(String format, Object... arguments) { add(Level.DEBUG, format, null, arguments); }

    @Override public void trace(String msg) { add(Level.TRACE, msg, null, null); }
    @Override public void trace(String msg, Throwable t) { add(Level.TRACE, msg, t, null); }
    @Override public void trace(String format, Object... arguments) { add(Level.TRACE, format, null, arguments); }

    // every level is held; the chosen logger filters on replay
    @Override public boolean isErrorEnabled() { return true; }
    @Override public boolean isWarnEnabled() { return true; }
    @Override public boolean isInfoEnabled() { return true; }
    @Override public boolean isDebugEnabled() { return true; }
    @Override public boolean isTraceEnabled() { return true; }
}
//___EOF___
