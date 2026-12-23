package org.metabit.platform.support.config.schema;

import org.metabit.platform.support.config.ConfigCheckedException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ConfigSchemaException extends ConfigCheckedException
{
    private final String       detail;
    private final int          line;
    private final int          column;
    private final List<String> problems; // null: the detail is the only problem

    /**
     * a schema refused for several problems at once, each named on its own.
     *
     * @param message  what is wrong with the schema, all problems included
     * @param problems the problems one by one, as {@link #getProblems()} returns them; copied
     * @since 0.9.1
     */
    public ConfigSchemaException(String message, List<String> problems)
        {
        super(ConfigExceptionReason.INPUT_INVALID);
        this.detail = message;
        this.line = 0;
        this.column = 0;
        this.problems = (problems == null || problems.isEmpty()) ? null : Collections.unmodifiableList(new ArrayList<>(problems));
        }

    /**
     * @param message what is wrong with the schema
     * @param line    line of the problem; line and column 0 if it concerns the schema as a whole
     * @param column  column of the problem
     */
    public ConfigSchemaException(String message, int line, int column)
        {
        super(ConfigExceptionReason.INPUT_INVALID);
        this.detail = message;
        this.line = line;
        this.column = column;
        this.problems = null;
        }

    public ConfigSchemaException(String message, Throwable cause, int line, int column)
        {
        super(ConfigExceptionReason.INPUT_INVALID);
        this.detail = message;
        this.line = line;
        this.column = column;
        this.problems = null;
        initCause(cause);
        }

    /**
     * the problems the schema was refused for, one by one, so a tool can list them separately.
     * For a schema refused for one reason (e.g. a JSON syntax error), a list of that one message.
     *
     * @return the problems; never empty
     * @since 0.9.1
     */
    public List<String> getProblems()
        {
        if (problems != null)
            { return problems; }
        return Collections.singletonList((detail == null) ? super.getMessage() : detail);
        }

    public int getLine()
        {
        return line;
        }

    public int getColumn()
        {
        return column;
        }

    @Override
    public String getMessage()
        {
        String text = (detail == null) ? super.getMessage() : super.getMessage()+": "+detail;
        if (line <= 0 && column <= 0)
            { return text; }
        return text+" at line "+line+", column "+column;
        }
}
//___EOF___
