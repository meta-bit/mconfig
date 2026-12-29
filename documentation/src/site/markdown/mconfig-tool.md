---
description: "Manage, inspect, and debug layered application configurations from the command line using the mConfig CLI companion tool."
---
# 4.1 mConfig Tool (`mconfig`)

The `mconfig` tool provides a command-line interface for inspecting and managing configurations. It allows you to list available configurations, show effective values, get detailed metadata for specific keys, search for configuration paths, and more.

## Installation

The tool is available as a "fat JAR" in the `mConfigTools` module. You can run it using:

```bash
java -jar mConfigTools-*.jar [OPTIONS] [COMMAND] [COMMAND_OPTIONS]
```

It is also distributed as a standalone executable in OS packages such as .deb.

## Subcommands

- `list`: List all available configurations for the given company and application.
- `show`: Print the effective configuration (all keys and values).
- `get`: Show detailed information for a specific key (value, type, source URI, scope, and description). The type
  is the one the schema declares; `Stored as:` shows the storage's type where it differs (always with `-v`), e.g.
  `STRING` for a value from a `.properties` file. JSON, YAML and TOML output carry typed values (`true`, `5`).
- `search-paths`: List all directories and storage locations where mConfig looks for files. Since 0.9.2 it starts
  with a context line (host, user, operating system, test mode); a location keyed by a fact (a ZooKeeper node per
  host, for example) shows the template it was bound from, `(keyed: …/hosts/{host})`, and a location others see too
  is marked `(shared)`. A location registered for a reason not visible from the path says so, e.g.
  `(from systemd ConfigurationDirectory=)` (since 0.9.2). JSON, YAML and TOML carry `"shared"`, `"keyed"` and
  `"origin"`. A secret directory declared in `MOUNTED_SECRETS_DIRECTORIES` (or with `--secrets-dir`) that is missing
  is listed as `(declared, not used: missing or unreadable)`, in the human format; the others report it with `-E`.
- `facts` (since 0.9.2): What mConfig knows about where it runs: each fact (host, user, OS, and role, zone etc. where
  someone set them) with its value, its key forms (what keyed locations use), its stability (`STABLE`, `EPHEMERAL`,
  `UNKNOWN`), who published it at which level (`EXPLICIT`, `CLOUD`, `DETECTED`), and whether it is conflicted. Takes
  `[COMPANY:]APPLICATION`, since the component file may assert facts. The tool's own factory has no facts from
  application code (`setFact`); environment variables such as `MCONFIG_ROLE` count only where the application allows
  runtime settings, which the tool does not. All output formats.

  ```text
  $ mconfig facts metabit:demoApp
  Facts for metabit / demoApp:
    host         = web01.example.com  (DETECTED by core, UNKNOWN, key forms [web01.example.com, web01])
    user         = app  (DETECTED by core, STABLE, key forms [app])
    os           = LINUX  (DETECTED by core, STABLE)
    environment  = prod  (EXPLICIT by component-file, STABLE, key forms [prod])
  ```
- `set`: Set or update a configuration entry. Supports `key=value` pairs or `-K/--key` with `-V/--value`. Requires a target `--scope` unless implied by schema.
- `monitor`: Monitor a configuration for real-time changes. Keeps running until interrupted.
- `modules` (since 0.9.0): For debugging and development. Lists the mConfig modules found, what each one
  contributes (storages, formats, loggers, …), and whether each contribution was used or refused, and why
  (disabled by `DISABLED_MODULE_IDS`, conflicting capability, failed self-test, not allowed). Also shows the
  storage order in effect, with each storage's category, and the storage instances: each storage's default
  instance and those made for sources the application added, used or not, and why. Takes
  `[COMPANY:]APPLICATION`, like `search-paths`, since a component file can change the decisions. All output formats
  (`-f JSON`, `CSV`, `YAML`, `TOML`); the reasons are for people to read, not to parse. In normal use you don't need
  to think about modules.

  ```text
  $ mconfig modules metabit:demoApp
  Modules for metabit / demoApp (report complete):
  Modules and contributions:
    + core: accepted
    + source-filesystem storage files: accepted
    - source-winregistry storage registry: refused (its test() refused to run with the current settings)
    …
  Storage order within a scope (highest first):
    1. RAM-RUNTIME (IN_MEMORY)
    …
    5. files (LOCAL)
    6. JAR (BUNDLED)
  Storage instances (in start order):
    + files files default: used
    …
  ```

  From code, the same report comes from `ConfigFactoryDiagnostics.of(factory)` (a `ModuleReport`), e.g. for a test
  that checks a module was really used.
- `schema check <file|dir>…` (since 0.9.1): Check schema files the way mConfig reads them at run time: the same
  file rules (regular file, `FILES_MAX_SIZE`, UTF-8) and the same parser, without company, application or a
  factory. Directories are searched recursively for `*.mconfig-schema.json`; a file given by name is checked
  whatever its name, with a warning if mConfig would not look for it. Every problem of a file is listed on its own
  line, with line and column for JSON syntax errors, followed by the warnings (unknown keys, a `DEFAULT` that does
  not fit its `TYPE`). Exit code 0 if mConfig would load every file, 1 if it would refuse one, 2 if a file or
  directory does not exist. `--strict` makes warnings count as failures (exit code 1), e.g. in CI. `-f JSON`, `YAML`
  and `TOML` for scripts.

  No file content is shown where a secret could be affected: for a file that mentions `SECRET` anywhere, a syntax
  error is given with line and column only, without the parser's text, which may quote a value. The problems
  mConfig itself names (missing `KEY`, mistyped or unenforced properties) name keys and properties, never values.

  ```text
  $ mconfig schema check src/main/resources/.config
  WARNINGS   src/main/resources/.config/acme/shop/cache.mconfig-schema.json  (cache)
      warning: a schema: the DEFAULT of key "ttl" does not match its TYPE or PATTERN; it is not used, the key needs a configured value.
  REFUSED    src/main/resources/.config/acme/shop/db.mconfig-schema.json
      error: 'password': FLAGS not enforced yet: SECRET (use "SECRET": true)
  OK         src/main/resources/.config/acme/shop/network.mconfig-schema.json  (network)
  3 file(s) checked: 1 refused, 1 with warnings.
  ```

  `schema check` checks the schema file itself; `validate` (experimental) checks configuration values against it.

### Experimental commands

These commands are not complete yet. They are hidden from `mconfig --help` and refused unless
`-X` / `--experimental` is given, before or after the command name (`mconfig -X validate …`).
Do not rely on their output in automation yet.

- `validate`: Validate a configuration against its schema. Checks the effective values only,
  not the values in each layer.
- `propose-schema`: Generate a draft `ConfigSchema` JSON from an existing configuration.
  Currently disabled; being rewritten for 0.9.6.
- `kubernetes-rbac`: Print a Role and RoleBinding for the ServiceAccount of a pod that reads its
  configuration through the Kubernetes sources. **The output is a broad template:** it grants read
  on all ConfigMaps and Secrets in the namespace. Restrict it with `resourceNames` to the
  resources you configured before applying it. A generator limited to the configured resources is
  planned for 0.9.7.

### `set` command options:
- `-V, --value=<value>`: The value to set. Shorthand `-V` is intentionally used for value (not for version).
- `-K, --key=<key>`: The key to set (optional when using `key=value` positional form).
- `-m, --comment=<text>`: Comment to associate with the entry (format support varies; shown with `get -v`).
- `-S, --scope=<scope>`: Target `ConfigScope` (`USER`, `HOST`, `SESSION`, `RUNTIME`, etc.).
- `-T, --type=<type>`: `ConfigEntryType` (optional, inferred from schema if available).
- `-F, --file-format=<fmt>`: Preferred file format when creating a new file (e.g., `PROPERTIES`, `YAML`, `TOML`).
- `-d, --dry-run`: Display what would be changed without performing the actual write.
- `--create`: Create missing parent directories and configuration files if they do not exist yet.

You can also pass one or more `key=value` pairs as positional arguments after the vector, e.g. `mconfig set acme:app:conf db.port=5432`.

N.B.: `set` keeps the comments and the order of entries in `.properties`, INI, TOML and YAML files (YAML through
SnakeYAML since 0.9.2). It writes JSON5 files through Jackson, which drops their comments; see [3.2 Comment Handling](comment-handling.md) for the
details and current limits.

### `monitor` command options:
- `--dump`: Print the full effective configuration before starting the monitor loop.
- `-v, --verbose`: Provide more detail about changes (e.g., the scope and source of the change).

## Global Options and Commands (verb/vector order)

The tool accepts both orders:
- `mconfig <verb> <vector> [...options]`
- `mconfig <vector> <verb> [...options]`

For example, `mconfig acme:app:conf show` is equivalent to `mconfig show acme:app:conf`.

Options can be placed both before and after the command (verb).

- `-c, --company=<name>`: Company name (default: `MCONFIG_COMPANY` env var). Use `""` (empty string) intentionally to omit the company segment in all paths/sources (e.g., `~/.config/myapp/`).
- `-a, --app=<name>`: Application name (default: `MCONFIG_APP` env var)
- `-C, --config=<name>`: Configuration name (default: `MCONFIG_CONFIG` env var)
- `-K, --key=<name>`: Specific configuration key
- `-f, --format=<format>`: Output format (`HUMAN`, `JSON`, `CSV`, `YAML`, `TOML`; any case). Default `HUMAN`.
- `-W, --whitesmiths`: Moderate Whitesmiths indentation for `JSON`, `YAML` and `TOML` output
- `-E, --show-events`: Also show the configuration events (e.g. parse warnings)
- `-v, --verbose`: Enable verbose output (shows source URIs and scopes)
- `--debug`: Enable debug logging for the CLI and underlying library
- `-l, --lang=<lang>`: Preferred language for descriptions (default: `en`)
- `-P, --path=[SCOPE:]DIR` (since 0.9.1, repeatable): Also search this directory, e.g. a temporary one or a copy
  of a production configuration. Its files are read as they are, `DIR/<config>.<ext>`, without company or
  application directories below it. Scope RUNTIME unless one is given (`-P USER:/tmp/conf`); a single letter
  before the colon is a Windows drive. The given directories rank first within their scope.
- `--exclusive` (since 0.9.1): Search only the directories given with `-P`: no standard directories, no
  environment variables, no bundled files, no registry. Schema defaults still apply. Use it to see what a directory
  holds on its own.
- `--secrets-dir=[SCOPE:][CONFIG=]DIR[/PREFIX*]` (since 0.9.2, repeatable): Also read this directory of secret files
  (Docker, Compose and Podman secrets, systemd credentials), one file per key: `DIR/<config>/<key>`, or with
  `CONFIG=` flat as `DIR/<key>`, optionally only the files starting with `PREFIX` (removed from the key). Scope
  SESSION unless one is given; e.g. `admin=/run/secrets/admin_*`.
- Environment variables `MCONFIG_ADDITIONAL_USER_DIRECTORIES` and `MCONFIG_ADDITIONAL_RUNTIME_DIRECTORIES`
  (comma-separated `[SCOPE:]DIR`): further directories, at USER and RUNTIME scope unless one is given; after those of
  `-P`. Since 0.9.2 they are treated as `-P` entries: scope names are checked, paths made absolute and `..`
  resolved, with a note on stderr where that changes the path.
- `-X, --experimental`: Allow the commands that are not complete yet (`validate`, `propose-schema`,
  `kubernetes-rbac`).

Since 0.9.2 an unknown option or a surplus argument ends the tool with exit code 2 and a message naming it. Before,
it was ignored without a word: a mistyped `-o JSON` left the output human-readable, which scripts did not notice.

Do not underestimate the power of "-v" verbose mode! Try it and see which
extra information you can get out of it.

## Shortened Syntax

For quick interactive use, the tool supports a positional vector in the format:
`[COMPANY:]APPLICATION[:SUBDIR...]:CONFIGNAME[@KEY]`

Notes:
- `COMPANY` is optional. Use a leading `:` to omit it: `:myapp:settings`.
- Optional `SUBDIR` components map to subdirectories under the application root (per Resource Configuration Layout).
- The optional key is introduced with `@` to avoid ambiguity: `...:CONFIGNAME@KEY`.
- Legacy `:CONFIGNAME:KEY` syntax is no longer supported.

Examples:
- `mconfig mycompany:myapp:database show` (with company)
- `mconfig :myapp:database show` (app-only)
  Both equivalent to `mconfig --company [""""] --app myapp --config database show`.

If company and application are already given, by `MCONFIG_COMPANY` and `MCONFIG_APP` or by `-c`/`-a`,
a single word is the configuration name for commands that work on one configuration
(`show`, `get`, `set`, `monitor`, `validate`); then you specify neither company nor application:

```bash
export MCONFIG_COMPANY=mycompany MCONFIG_APP=myapp
mconfig mailer show
mconfig mailer@smtp/port get
```

Without both of them, a single word is the application, as before. For `list` and `search-paths`, which
take no configuration name, a single word is always the application.

**Scope suffix `%`** (since 0.9.1): `...@KEY%SCOPE` is short for `-S SCOPE`. For `get`, it restricts the scopes read
(`%USER,HOST` for several); for `set`, it names the scope written to (one only; `-S` wins over the suffix). Other
commands refuse it. Text after the last `%` that is not a scope name stays part of the key (`@load%max`). In the
`@KEY=VALUE` form of `set`, everything after `=` is the value, `%` included; put the suffix on the vector and the
pair in its own argument instead.

```bash
mconfig mycompany:myapp:database@port%HOST get
mconfig set mycompany:myapp:database%USER port=5432
```

**A file in place of the vector** (since 0.9.1): `FILE[@KEY]` names a configuration file directly. Its name without
extension is the configuration name, and only its directory is searched, as with `-P DIR --exclusive`. Other
formats of the same name in that directory (`network.properties` next to `network.yaml`) are read too. A schema
file next to it is not applied. This form is recognised only if the file exists; otherwise the text is read as
the vector above.

```bash
mconfig show /tmp/support-case/network.yaml
mconfig get ./network.properties@port -v
```

## Environment Variables

The tool automatically picks up the following environment variables if the corresponding options are not provided:
- `MCONFIG_COMPANY`
- `MCONFIG_APP`
- `MCONFIG_CONFIG`

Test/CI note: The CLI does not enable Test Mode by default. For isolated tests, you can direct discovery to temporary directories via the JVM system property `TESTMODE_DIRECTORIES` (e.g., `-DTESTMODE_DIRECTORIES=USER:/tmp/testdir`).

## Examples

1. List configurations:
   ```bash
   mconfig --company mycomp --app myapp list
   ```
   A search path that cannot be read for lack of access rights is reported on stderr
   (`Warning: search path not readable (permission denied): ...`), also for a directory below a parent
   without access rights; the list is incomplete then. Since 0.9.1 the same holds for `get`, `show`,
   `search-paths` (which marks the directory `(unreadable)`), `validate` and `set`; see [Directories You May Not Read, and Exit Codes](#directories-you-may-not-read-and-exit-codes).

2. Show effective configuration:
   ```bash
   mconfig mycomp:myapp:settings show
   # OR
   mconfig show --company mycomp --app myapp --config settings
   ```

3. Get value and metadata for a specific key:
   ```bash
   mconfig mycomp:myapp:db@password get
   ```

4. Change output to JSON for scripting:
   ```bash
   mconfig mycomp:myapp:settings show -f JSON
   ```

5. See where the values in your configuration are coming from:
   ```bash
   mconfig mycomp:myapp:settings show -v
   ```

6. Set a configuration value:
   ```bash
   mconfig mycomp:myapp:db:user set --value="dbuser" --scope=USER
   ```

7. Update a configuration value with dry-run and validation:
   ```bash
   mconfig mycomp:myapp:settings:timeout set -V 30 -S HOST -T NUMBER --dry-run
   ```

8. Monitor configuration changes:
  This one's for you, SRE and developers!
   ```bash
   mconfig mycomp:myapp:settings monitor --dump -v
   mconfig :myapp:settings monitor --dump -v  # app-only
   ```

9. App-only examples (omit company segment):
   ```bash
   mconfig -c "" myapp list
   mconfig :myapp:db get password
   ```

## Directories You May Not Read, and Exit Codes

Each user sees the configuration their own permissions allow. When you inspect a service running under another
account, a directory it reads may be closed to you, for instance a HOST directory with database credentials that
only root may enter. mConfig then shows a plausible value from a lower scope, or the schema default, where the service
reads another one. So that this does not go unnoticed (since 0.9.1):

- every command prints a warning on stderr for each such directory, and a note that the result may be incomplete;
  stdout stays machine-readable;
- `search-paths` lists the directory with the marker `(unreadable)`, in JSON, YAML and TOML as `"readable": false`,
  in CSV in the last column `Readable`;
- `get`, `show`, `list`, `search-paths` and `validate` end with exit code 3 instead of 0. `set` keeps 0, since its
  write is complete.

```text
$ mconfig mycomp:myapp:db:service get development.mode
Key:         development.mode
Value:       false
Scope:       PRODUCT
...
Warning: search path not readable (permission denied): config:[HOST]:files:/etc/opt/mycomp/myapp/db
Warning: the result may be incomplete; a process with other access rights may see different values.
$ echo $?
3
```

Run the command with the service's rights (`sudo -u <service user> mconfig ...`) to see what the service sees. A
directory you may enter but not list (`0711`) is not reported: its files are read by name. Once its permissions
allow it, a directory is read without restarting the application; the library reports the same case with a
`SKIPPED_PERMISSION_DENIED` event ([Events](config-events.md)).

| Exit code | Meaning                                                             |
|:----------|:--------------------------------------------------------------------|
| 0         | success                                                             |
| 1         | error; also key not found, validation failed                        |
| 2         | invalid command line; also an unknown option (since 0.9.2)          |
| 3         | success, but the result may be incomplete (a directory not readable) |
