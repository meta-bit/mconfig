package org.metabit.platform.support.config.impl.format.ini;

import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

public class INIConfigLayer implements ConfigLayerInterface
{
    private final INIFileFormat                  ourFormat;
    private final Map<String, Map<String, String>> data;
    private final Map<String, List<String>>       sectionLeadingComments;
    private final List<String>                    globalHeaderComments;
    private final Map<String, String>             sectionInlineComments;
    private final Map<String, Map<String, List<String>>> keyLeadingComments;
    private final Map<String, Map<String, String>> keyInlineComments;
    private final ConfigStorageLocation            source;
    private final boolean                          trimValueStringsFlag;
    private final boolean                        writeableFlag;
    private final boolean                        writeCacheFlag;
    private final boolean                        readCommentsFlag;
    private final boolean                        writeCommentsFlag;
    private       int                            writeChanges;

    /** @param location the layer's own location, made by the storage; reported as is */
    public INIConfigLayer(FactorySettings settings, ConfigStorageLocation location, INIFileFormat format)
        {
        this.source = location;
        this.ourFormat = format;
        this.writeableFlag = location.isWriteable();
        this.trimValueStringsFlag = settings.getBoolean(ConfigFeature.TRIM_TEXTVALUE_SPACES);
        this.writeCacheFlag = !settings.getBoolean(ConfigFeature.WRITE_SYNC);
        this.readCommentsFlag = settings.getBoolean(ConfigFeature.COMMENTS_READING);
        this.writeCommentsFlag = settings.getBoolean(ConfigFeature.COMMENTS_WRITING);
        this.data = new LinkedHashMap<>();
        this.sectionLeadingComments = new LinkedHashMap<>();
        this.globalHeaderComments = new ArrayList<>();
        this.sectionInlineComments = new LinkedHashMap<>();
        this.keyLeadingComments = new LinkedHashMap<>();
        this.keyInlineComments = new LinkedHashMap<>();
        this.writeChanges = 0;
        }

    /**
     * read INI content. A line that is neither blank, a comment, a section header nor {@code key=value} makes the whole
     * content invalid: an unclosed section header, a line without {@code =}, an empty key. Skipping such lines would
     * drop settings without notice; the storage reports the exception and continues without this layer.
     * A leading UTF-8 byte order mark (Notepad writes one) is ignored.
     *
     * @param reader the content
     * @throws IOException          on read failure
     * @throws ConfigParseException for a malformed line; with its line number, never with its content
     */
    public void load(BufferedReader reader) throws IOException, ConfigParseException
        {
        String line;
        String currentSection = "";
        List<String> pendingComments = new ArrayList<>();
        int lineNumber = 0;
        while ((line = reader.readLine()) != null)
            {
            lineNumber++;
            if ((lineNumber == 1) && line.startsWith("﻿"))
                {
                line = line.substring(1);
                }
            String trimmed = line.trim();
            if (trimmed.isEmpty())
                {
                if (!pendingComments.isEmpty())
                    {
                    globalHeaderComments.addAll(pendingComments);
                    pendingComments.clear();
                    }
                continue;
                }
            if (trimmed.startsWith(";") || trimmed.startsWith("#"))
                {
                pendingComments.add(trimmed);
                continue;
                }
            if (trimmed.startsWith("["))
                {
                int close = trimmed.indexOf(']');
                if (close < 0)
                    {
                    throw malformedLine(lineNumber, currentSection, "section header without ']'");
                    }
                currentSection = trimmed.substring(1, close).trim();
                if (!pendingComments.isEmpty())
                    {
                    sectionLeadingComments.put(currentSection, new ArrayList<>(pendingComments));
                    pendingComments.clear();
                    }
                String remainder = trimmed.substring(close + 1).trim();
                String inlineComment = parseInlineComment(remainder);
                if (inlineComment != null)
                    {
                    sectionInlineComments.put(currentSection, inlineComment);
                    }
                }
            else
                {
                int index = line.indexOf('=');
                if (index < 0)
                    {
                    throw malformedLine(lineNumber, currentSection, "line without '='");
                    }
                String key = line.substring(0, index).trim();
                if (key.isEmpty())
                    {
                    throw malformedLine(lineNumber, currentSection, "empty key");
                    }
                String value = line.substring(index + 1);
                InlineCommentSplit split;
                String unindented = value.stripLeading();
                if (unindented.startsWith("\""))
                    {
                    // quoted value (since 0.9.0): taken as is, never trimmed; only a comment may follow
                    IniValues.Quoted quoted = IniValues.parseQuoted(unindented);
                    if (quoted == null)
                        {
                        throw malformedLine(lineNumber, currentSection, "quoted value without closing '\"'");
                        }
                    split = splitInlineComment(quoted.rest);
                    if (!split.value.isBlank())
                        {
                        throw malformedLine(lineNumber, currentSection, "text after the closing '\"' of a quoted value");
                        }
                    value = quoted.value;
                    }
                else
                    {
                    split = splitInlineComment(value);
                    value = split.value;
                    if (trimValueStringsFlag)
                        {
                        value = value.trim();
                        }
                    }

                // Hierarchical normalization: combine section and key, then re-split by last slash
                String fullKey = currentSection.isEmpty() ? key : currentSection + "/" + key;
                int lastSlash = fullKey.lastIndexOf('/');
                String normalizedSection = lastSlash >= 0 ? fullKey.substring(0, lastSlash) : "";
                String normalizedKey = lastSlash >= 0 ? fullKey.substring(lastSlash + 1) : fullKey;

                data.computeIfAbsent(normalizedSection, k -> new LinkedHashMap<>()).put(normalizedKey, value);
                if (!pendingComments.isEmpty())
                    {
                    keyLeadingComments
                            .computeIfAbsent(normalizedSection, k -> new LinkedHashMap<>())
                            .put(normalizedKey, new ArrayList<>(pendingComments));
                    pendingComments.clear();
                    }
                if (split.inlineComment != null)
                    {
                    keyInlineComments
                            .computeIfAbsent(normalizedSection, k -> new LinkedHashMap<>())
                            .put(normalizedKey, split.inlineComment);
                    }
                }
            }
        }

    /** fixed texts only: the line itself may hold a secret value. */
    private ConfigParseException malformedLine(int lineNumber, String section, String what)
        {
        return ConfigParseException.builder(ourFormat.getFormatID(), "not valid INI")
                .position(lineNumber, 1)
                .keyPath(section)
                .errorType(what)
                .event(ConfigEvent.Kind.UNSUPPORTED_SYNTAX, "INI_PARSE_FAILED")
                .remediation(ConfigEvent.Remediation.FIX_SYNTAX, "Fix the line: use key=value, a [section] header, or a comment starting with ';' or '#'.")
                .build();
        }

    private String[] splitHierarchicalKey(String hierarchicalKey)
        {
        int index = hierarchicalKey.lastIndexOf('/');
        if (index >= 0)
            {
            return new String[]{hierarchicalKey.substring(0, index), hierarchicalKey.substring(index + 1)};
            }
        return new String[]{"", hierarchicalKey};
        }

    @Override
    public ConfigEntry getEntry(String hierarchicalKey)
        {
        String[] parts = splitHierarchicalKey(hierarchicalKey);
        String section = parts[0];
        String key = parts[1];

        Map<String, String> sectionData = data.get(section);
        if (sectionData != null)
            {
            String value = sectionData.get(key);
            if (value != null)
                {
                ConfigEntryMetadata meta = ConfigEntryMetadata.ofLayer(this);
                if (readCommentsFlag)
                    {
                    List<String> leading = getKeyLeadingComments(section, key);
                    String inline = getKeyInlineComment(section, key);
                    if (leading != null && !leading.isEmpty())
                        {
                        meta.setComment(String.join("\n", leading));
                        }
                    if (inline != null)
                        {
                        String current = meta.getComment();
                        meta.setComment(current == null ? inline : current + " " + inline);
                        }
                    }
                return new GenericConfigEntryLeaf(hierarchicalKey, value, ConfigEntryType.STRING, meta);
                }
            }
        return null;
        }

    @Override
    public boolean isEmpty()
        {
        return data.isEmpty();
        }

    @Override
    public ConfigScope getScope()
        {
        return source.getScope();
        }

    @Override
    public int compareTo(ConfigLayerInterface o)
        {
        return this.getScope().ordinal() - o.getScope().ordinal();
        }

    @Override
    public Iterator<String> tryToGetKeyIterator()
        {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> sectionEntry : data.entrySet())
            {
            String sectionPrefix = sectionEntry.getKey().isEmpty() ? "" : sectionEntry.getKey() + "/";
            for (String key : sectionEntry.getValue().keySet())
                {
                keys.add(sectionPrefix + key);
                }
            }
        return keys.iterator();
        }

    @Override
    public boolean isWriteable()
        {
        return writeableFlag;
        }

    @Override
    public void writeEntry(ConfigEntry entryToWrite) throws ConfigCheckedException
        {
        if (!writeableFlag)
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.NOT_WRITEABLE);
            }
        String hierarchicalKey = entryToWrite.getKey();
        String[] parts = splitHierarchicalKey(hierarchicalKey);
        String section = parts[0];
        String key = parts[1];

        data.computeIfAbsent(section, k -> new LinkedHashMap<>()).put(key, entryToWrite.getValueAsString());

        if (writeCommentsFlag && entryToWrite.getComment() != null)
            {
            String comment = entryToWrite.getComment();
            List<String> commentLines = new ArrayList<>();
            // Merge logic: Existing comments first, then programmatic
            List<String> existing = getKeyLeadingComments(section, key);
            if (existing != null && !readCommentsFlag)
                {
                commentLines.addAll(existing);
                }

            for (String line : comment.split("\n"))
                {
                String formattedLine;
                if (!line.startsWith(";") && !line.startsWith("#"))
                    {
                    formattedLine = "; " + line;
                    }
                else
                    {
                    formattedLine = line;
                    }
                
                if (!commentLines.contains(formattedLine))
                    {
                    commentLines.add(formattedLine);
                    }
                }
            keyLeadingComments.computeIfAbsent(section, k -> new LinkedHashMap<>()).put(key, commentLines);
            }

        writeChanges++;
        if (!writeCacheFlag)
            {
            ourFormat.writeINI(this);
            writeChanges = 0;
            }
        }

    @Override
    public int flush() throws ConfigCheckedException
        {
        if (writeChanges > 0)
            {
            ourFormat.writeINI(this);
            int tmp = writeChanges;
            writeChanges = 0;
            return tmp;
            }
        return 0;
        }

    @Override
    public ConfigStorageLocation getLocation()
        {
        return source;
        }

    public Map<String, Map<String, String>> getData()
        {
        return data;
        }

    List<String> getSectionLeadingComments(String section)
        {
        return sectionLeadingComments.get(section);
        }

    String getSectionInlineComment(String section)
        {
        return sectionInlineComments.get(section);
        }

    public List<String> getGlobalHeaderComments()
        {
        return globalHeaderComments;
        }

    List<String> getKeyLeadingComments(String section, String key)
        {
        Map<String, List<String>> sectionMap = keyLeadingComments.get(section);
        if (sectionMap == null)
            {
            return null;
            }
        return sectionMap.get(key);
        }

    String getKeyInlineComment(String section, String key)
        {
        Map<String, String> sectionMap = keyInlineComments.get(section);
        if (sectionMap == null)
            {
            return null;
            }
        return sectionMap.get(key);
        }

    private String parseInlineComment(String value)
        {
        if (value == null || value.isEmpty())
            {
            return null;
            }
        InlineCommentSplit split = splitInlineComment(value);
        return split.inlineComment;
        }

    private InlineCommentSplit splitInlineComment(String valuePart)
        {
        if (valuePart == null)
            {
            return new InlineCommentSplit("", null);
            }
        int idx = -1;
        char delimiter = 0;
        boolean seenNonSpace = false;
        for (int i = 0; i < valuePart.length(); i++)
            {
            char ch = valuePart.charAt(i);
            if (ch == ';' || ch == '#')
                {
                if (!seenNonSpace)
                    {
                    idx = i;
                    delimiter = ch;
                    break;
                    }
                if (i > 0 && Character.isWhitespace(valuePart.charAt(i - 1)))
                    {
                    idx = i;
                    delimiter = ch;
                    break;
                    }
                }
            if (!Character.isWhitespace(ch))
                {
                seenNonSpace = true;
                }
            }
        if (idx < 0)
            {
            return new InlineCommentSplit(valuePart, null);
            }
        String value = valuePart.substring(0, idx);
        String commentBody = valuePart.substring(idx + 1).trim();
        String inline = delimiter + (commentBody.isEmpty() ? "" : " " + commentBody);
        return new InlineCommentSplit(value, inline);
        }

    private static final class InlineCommentSplit
    {
        private final String value;
        private final String inlineComment;

        InlineCommentSplit(String value, String inlineComment)
            {
            this.value = value;
            this.inlineComment = inlineComment;
            }
    }
}
