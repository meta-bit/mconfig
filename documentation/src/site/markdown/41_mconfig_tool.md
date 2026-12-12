# 4.1 mConfig Tool (`mconfig`)

The `mconfig` tool provides a command-line interface for inspecting and managing configurations. It allows you to list available configurations, show effective values, get detailed metadata for specific keys, search for configuration paths, and more.

## 4.1.1 Installation

The tool is available as a "fat JAR" in the `mConfigTools` module. You can run it using:

```bash
java -jar mConfigTools-*.jar [OPTIONS] [COMMAND] [COMMAND_OPTIONS]
```

It is also distributed as a standalone executable in OS packages such as .deb.

## 4.1.2 Subcommands

- `list`: List all available configurations for the given company and application.
- `show`: Print the effective configuration (all keys and values).
- `get`: Show detailed information for a specific key (value, type, source URI, scope, and description).
- `search-paths`: List all directories and storage locations where mConfig looks for files.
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

### 4.1.2.1 `set` command options:
- `-V, --value=<value>`: The value to set. Shorthand `-V` is intentionally used for value (not for version).
- `-K, --key=<key>`: The key to set (optional when using `key=value` positional form).
- `-m, --comment=<text>`: Comment to associate with the entry (format support varies; shown with `get -v`).
- `-S, --scope=<scope>`: Target `ConfigScope` (`USER`, `HOST`, `SESSION`, `RUNTIME`, etc.).
- `-T, --type=<type>`: `ConfigEntryType` (optional, inferred from schema if available).
- `-F, --file-format=<fmt>`: Preferred file format when creating a new file (e.g., `PROPERTIES`, `YAML`, `TOML`).
- `-d, --dry-run`: Display what would be changed without performing the actual write.
- `--create`: Create missing parent directories and configuration files if they do not exist yet.

You can also pass one or more `key=value` pairs as positional arguments after the vector, e.g. `mconfig set acme:app:conf db.port=5432`.

N.B.: Some file formats may lose comments on write access. TOML, .INI, and .PROPERTIES are known to be safe.

### 4.1.2.2 `monitor` command options:
- `--dump`: Print the full effective configuration before starting the monitor loop.
- `-v, --verbose`: Provide more detail about changes (e.g., the scope and source of the change).

## 4.1.3 Global Options and Commands (verb/vector order)

The tool accepts both orders:
- `mconfig <verb> <vector> [...options]`
- `mconfig <vector> <verb> [...options]`

For example, `mconfig acme:app:conf show` is equivalent to `mconfig show acme:app:conf`.

Options can be placed both before and after the command (verb).

- `-c, --company=<name>`: Company name (default: `MCONFIG_COMPANY` env var). Use `""` (empty string) intentionally to omit the company segment in all paths/sources (e.g., `~/.config/myapp/`).
- `-a, --app=<name>`: Application name (default: `MCONFIG_APP` env var)
- `-C, --config=<name>`: Configuration name (default: `MCONFIG_CONFIG` env var)
- `-K, --key=<name>`: Specific configuration key
- `-o, --output=<format>`: Output format (`HUMAN`, `JSON`, `CSV`)
- `-v, --verbose`: Enable verbose output (shows source URIs and scopes)
- `--debug`: Enable debug logging for the CLI and underlying library
- `-l, --lang=<lang>`: Preferred language for descriptions (default: `en`)

Do not underestimate the power of "-v" verbose mode! Try it and see which
extra information you can get out of it.

## 4.1.4 Shortened Syntax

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

## 4.1.5 Environment Variables

The tool automatically picks up the following environment variables if the corresponding options are not provided:
- `MCONFIG_COMPANY`
- `MCONFIG_APP`
- `MCONFIG_CONFIG`

Test/CI note: The CLI does not enable Test Mode by default. For isolated tests, you can direct discovery to temporary directories via the JVM system property `TESTMODE_DIRECTORIES` (e.g., `-DTESTMODE_DIRECTORIES=USER:/tmp/testdir`).

## 4.1.6 Examples

1. List configurations:
   ```bash
   mconfig --company mycomp --app myapp list
   ```
   A search path that cannot be read for lack of access rights is reported on stderr
   (`Warning: search path not readable (permission denied): ...`), also for a directory below a parent
   without access rights; the list is incomplete then.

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
