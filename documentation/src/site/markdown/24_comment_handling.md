---
description: "How mConfig keeps comments and the order of entries intact when it writes to configuration files, which format modules do so, and how to add comments from code."
---
# 2.4 Comment Handling in mConfig

Comments in configuration files are an important source of information for users. They explain options, record
decisions, give context, or point to documentation. When a program changes a value, they should still be there
afterwards, and so should the order in which a person arranged the entries.

**mConfig keeps comments and the order of entries when it writes to an existing file**, with the format modules
listed below: when your code calls `put()`, and when an operator runs `mconfig set`. 

Most ways of writing configuration
from Java lose both. `java.util.Properties.store()` drops every comment, writes the keys in hash order, and adds a
timestamp line; data-binding libraries such as Jackson rewrite the file from the values alone, so its comments are
gone after the first write. 
Avoid this by using mConfig and its respective format modules.

You need no setting for this. The `COMMENTS_…` settings below only decide whether comments are also *read into*
`ConfigEntry` objects, and whether comments from code are *written*; existing comments are kept either way.

## Why

A configuration file is often a person's document as much as a program's input: an operator or administrator
maintains it, and its comments explain options, record decisions and point to documentation. mConfig treats it that
way:

- **Comments are for people.** mConfig never interprets them: no directives, no "shebang" logic in comments.
- **Keep what was not changed.** A program that changes one value must not destroy the rest of the file: its
  comments, and the order a person gave its entries.
- **Read-write symmetry.** A file that is read and written back without disfiguring changes keeps its meaning and its
  documentation.

## Which formats keep comments

What happens to a file when one value in it is changed and one key is added:

| Format        | Module                           | Comments kept | Order kept | Notes                                                                                                                                                                                                                                                                                                                                   |
|:--------------|:---------------------------------|:--------------|:-----------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `.properties` | `mConfigFormatJavaProperties`    | Yes           | Yes        | The layout is tidied: `key: value` and `key value` become `key=value`, continuation lines are joined, blank lines between entries are dropped. A comment block separated from the next key by a blank line moves to the top of the file.                                                                                                |
| INI           | `mConfigFormatINI`               | Yes           | Yes        | Inline comments (`port = 8080 ; …`) are kept. Blank lines within a section are dropped.                                                                                                                                                                                                                                                 |
| TOML          | `mConfigFormatTOML`              | Partially     | Yes        | Comments directly above keys and tables, and inline comments of keys and tables, are kept. Currently lost: comment blocks followed by a blank line (including one at the top of the file) and comments at the end of the file. Comments inside a multi-line array get a second `#`, and an item's inline comment moves to its own line. |
| YAML          | `mConfigFormatYAMLwithSnakeYAML` | Mostly        | Yes        | Comments and blank lines are kept, except the inline comment on the line of a value that is changed.                                                                                                                                                                                                                                    |
| TOML          | `mConfigFormatTOMLwithJackson`   | No            | Yes        | Tables are written as dotted keys (`server.port = …`).                                                                                                                                                                                                                                                                                  |
| YAML          | `mConfigFormatYAMLwithJackson`   | No            | Yes        |                                                                                                                                                                                                                                                                                                                                         |
| JSON5         | `mConfigFormatJSONwithJackson`   | No            | Yes        | Comments are read, but the file is written back without them, in JSON syntax.                                                                                                                                                                                                                                                           |
| JSON          | `mConfigFormatJSONwithJackson`   | (none)        | Yes        | JSON has no comments.                                                                                                                                                                                                                                                                                                                   |

The flaws noted for the native modules are being worked on; the aim is that every module of `mconfigstandard`, and the
`mconfig` tool, keep comments intact.

### If comments matter: choosing modules

- **`mconfigbasic`** writes `.properties` files only, and keeps their comments.
- **`mconfigstandard`** contains the Jackson modules for YAML and TOML, so as it stands using Jackson, **YAML and TOML files lose
  their comments when mConfig writes to them** (`.properties` and INI files keep them). To keep them, add the
  SnakeYAML and native TOML modules and switch the Jackson ones off, so that only one module handles each format:

  ```xml
  <dependency>
      <groupId>org.metabit.platform.support.config</groupId>
      <artifactId>mconfigformatyamlwithsnakeyaml</artifactId>
      <version>${mconfig.version}</version>
  </dependency>
  <dependency>
      <groupId>org.metabit.platform.support.config</groupId>
      <artifactId>mconfigformattoml</artifactId>
      <version>${mconfig.version}</version>
  </dependency>
  ```

  and in your [component file](16_configuring_mconfig.md) `src/main/resources/.config/<company>/<app>/mconfig.properties`:

  ```properties
  DISABLED_MODULE_IDS=format-yaml-jackson,format-toml-jackson
  ```

  (or `builder.setFeature(ConfigFeature.DISABLED_MODULE_IDS, List.of("format-yaml-jackson", "format-toml-jackson"))`
  in code). Keep JSON files with Jackson; JSON has no comments, and JSON5 has no other module yet.
- **The `mconfig` tool** keeps comments in `.properties`, INI and TOML files; it writes YAML and JSON5 through
  Jackson, so `mconfig set` on a YAML file loses its comments for now.

## Comments from code

Besides keeping existing comments, mConfig can add comments of its own:

1.  **Description from the schema**: when an entry is created, mConfig can write the `DESCRIPTION` from its
    [schema](23_configuration_schemas.md) as a comment above it (`DESCRIPTION_ON_CREATE`).
2.  **Explicit comments**: code can set a comment on a `ConfigEntry` with `setComment(String)`, for example to document
    an automated change (`# AUTO-REDUCED: disk space was below 5%`).

Both are written by `mConfigFormatJavaProperties`, `mConfigFormatINI` and `mConfigFormatTOML`.

## Settings

- **`COMMENTS_READING`** (default: `false`): makes comments available on `ConfigEntry` (`getComment()`). Which lines
  belong to which key is decided by the rules below, which may not fit every file.
- **`COMMENTS_WRITING`** (default: `false`): writes comments from code (`setComment()`) to the file.
- **`DESCRIPTION_ON_CREATE`** (default: `false`): uses the schema's `DESCRIPTION` as the comment of a new entry.

Existing comments are kept whatever these are set to.

## How comments are assigned

### Multi-line comments
- **Representation**: a single `String` with `\n` line separators.
- **Markers**: on reading, the format's markers (`#`, `!`, `;`) stay part of the text.
- **Writing**: each line gets the format's primary marker if it has none.

### Association
- **Leading comments**: consecutive comment lines directly above a key belong to that key.
- **Header comments**: a comment block followed by a blank line belongs to no key. It is kept, and written at the top
  of the file (in `.properties` files also when it stood between entries).
- **Inline comments**: a comment on the same line as a value is added to that entry's comment, where the format has
  inline comments.

### Merging
When an entry is written, its comment is put together in this order, duplicate lines removed:
1.  **Description from the schema**: if `DESCRIPTION_ON_CREATE=true` and the entry is new.
2.  **Existing comments**: from the file.
3.  **Comments from code**: set with `ConfigEntry.setComment()`.
