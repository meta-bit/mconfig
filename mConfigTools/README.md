# mConfig CLI tool

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigTools",
  "alternateName": "mconfig CLI",
  "description": "The mconfig command: see where every configuration value of an application comes from. Reads, sets and validates configuration across files, environment variables, the Windows registry and Kubernetes ConfigMaps, shows which of mConfig's ten scopes supplies each value (get -v), and watches changes live (monitor). Exports JSON, YAML, TOML or CSV for scripts and CI pipelines; secrets show as [REDACTED] unless explicitly revealed.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "runtimePlatform": "Cross-platform",
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "cli, devops, configuration, configuration-audit, monitoring, validation, environment-variables, kubernetes, windows-registry, json, yaml, toml, secrets, picocli"
}
</script>
-->

mConfig CLI: 60-Second "Magic" Cheat Sheet

Configuration doesn't need to be a "black box."
Use the mconfig tool to audit, troubleshoot, and automate your environment instantly.

1. The "Why is it doing that?" Audit
   Ever wonder which of your 10 ConfigScopes is actually providing the value you get in the end?
   Stop guessing and see the "Effective Value" along with its precise origin.

```bash
# Get the effective value, scope (USER, HOST, etc.), and source URI
mconfig mycompany:myapp:database get port -v

# Every place that sets it, highest priority first: what overrides what, rejected values and the schema default
# included (since 0.9.2; secret values [REDACTED] unless --reveal; -f JSON/YAML/TOML/CSV too)
mconfig mycompany:myapp:database get port --trace
```

```text
Key:         port
Schema type: NUMBER
Trace:       highest priority first
  1. USER         "8080"  file:///home/me/.config/mycompany/myapp/database.properties  <- in use
  2. HOST         "9090"  file:///etc/opt/mycompany/myapp/database.properties
```

2. The "Live-Tail" Monitor
   Stop restarting your application to test configuration changes. 
   Watch your configuration tree update in real-time as you edit files or registry keys
   (or when K8s ConfigMap changes are pushed to your cluster).

```bash
# Monitor settings for changes and dump the delta to the console
mconfig mycompany:myapp:settings monitor --dump -v
``` 

3. The "Instant Schema" Creator
   Have a mess of legacy properties and no documentation? 
   Let mConfig write your first Config Schema for you.

```bash
# Scan existing configs and propose a type-safe JSON schema
mconfig -X mycompany:myapp:legacy-app propose-schema > schema.json
```
Move from "loose strings" to Type-Safe Validation in seconds.

> **Not available yet:** `propose-schema` is experimental and currently disabled; it is being
> rewritten for 0.9.6. See [Experimental commands](../documentation/src/site/markdown/mconfig-tool.md#experimental-commands).

   Already have schemas? Check them before they ship, with the same rules mConfig applies at run time:

```bash
# Every problem of every schema file, with line and column; exit code 1 if mConfig would refuse one
mconfig schema check src/main/resources/.config
# In CI: warnings (unknown keys, unusable DEFAULTs) fail the job too
mconfig schema check --strict -f JSON src/main/resources/.config
```

4. The DevOps Pipeline Bridge
   Automate your infrastructure by extracting values in machine-readable format for jq, Python, or Bash scripts.

```bash
# Export the effective configuration as a JSON object
mconfig mycompany:myapp:network show -f JSON | jq '.timeout'
```

5. The "Where am I?" Check
   Which host name, user and OS does mConfig see, which role or zone was asserted, and which per-host nodes will it read?

```bash
# Every fact with value, key forms, stability and who published it (since 0.9.2)
mconfig mycompany:myapp facts
```

## Shortcuts

```bash
# Provide context first, then key
mconfig mycompany:myapp:config get database/port

# Set using key=value shorthand (scope still required)
mconfig mycompany:myapp:config set database/port=5432 --scope user
```

## Output formats

```bash
# YAML and TOML output are supported alongside JSON/CSV/HUMAN
mconfig mycompany:myapp:config show -f YAML
mconfig mycompany:myapp:config show -f TOML
```

## Secrets

Values of secret entries (schema `"SECRET": true`, or from a secrets source such as Vault) are
shown as `[REDACTED]` in every command and output format; key, scope and source stay visible.
`set` does not echo a secret value either. To see one value in plain text, ask for it explicitly:

```bash
mconfig mycompany:myapp:database get password --reveal
```

See [Where secret values may appear](../documentation/src/site/markdown/secrets-concept.md#where-secret-values-may-appear).

## Directories you may not read

You see the configuration your own permissions allow. A directory in the search list that you may not enter, such
as a HOST directory readable for root only, is reported on stderr, and the values shown may differ from what the
service reads:

```text
Warning: search path not readable (permission denied): config:[HOST]:files:/etc/opt/mycompany/myapp/db
Warning: the result may be incomplete; a process with other access rights may see different values.
```

`search-paths` marks such a directory `(unreadable)` (`"readable": false` in structured formats). The commands
`get`, `show`, `list`, `search-paths` and `validate` then end with exit code 3 instead of 0; run them with the
service's rights (e.g. `sudo -u`) to see what it sees.

Exit codes: `0` success, `1` error (also: key not found, validation failed), `2` invalid command line (since 0.9.2
also an unknown option or a surplus argument, which were ignored before), `3` success, but the result may be
incomplete.

## Scope filtering and file format hints

```bash
# Restrict get to specific scopes
mconfig mycompany:myapp:config get database/port --scope USER,HOST

# Prefer a file format when a new layer must be created (set)
mconfig mycompany:myapp:config set database/port=5432 --scope USER --file-format TOML

# The same scope choice as a suffix of the vector
mconfig mycompany:myapp:config@database/port%USER,HOST get
```

## Directories outside the normal search

```bash
# Also search a directory (RUNTIME scope, or the scope given before a colon)
mconfig mycompany:myapp:config show -P /tmp/support-case
mconfig mycompany:myapp:config show -P HOST:/tmp/etc-copy

# Only that directory: no standard directories, environment variables or bundled files
mconfig mycompany:myapp:config show -P /tmp/support-case --exclusive

# A file instead of the vector: its directory only, its name is the configuration
mconfig show /tmp/support-case/config.yaml
mconfig get /tmp/support-case/config.yaml@database/port -v

# A secret directory, one file per key (since 0.9.2; sets MOUNTED_SECRETS_DIRECTORIES for this call).
# DIR/<config>/<key>, or with CONFIG= flat; PREFIX* takes only matching files and removes the prefix from the key.
# SESSION scope unless given. Values show as [REDACTED].
mconfig mycompany:myapp:admin show --secrets-dir 'admin=/run/secrets/admin_*'
mconfig mycompany:myapp:admin get password --secrets-dir 'admin=/run/secrets/admin_*' --reveal
mconfig mycompany:myapp search-paths --secrets-dir /run/app-secrets    # a missing one: "declared, not used"
mconfig mycompany:myapp:admin show --secrets-dir 'admin=/run/secrets/admin_*' --exclusive
```

The CLI makes `-P` and `--secrets-dir` directories absolute and resolves `..`, because you typed them yourself.
Where the result differs from what you typed, it prints the directory it uses on stderr, e.g.
`Note: --secrets-dir "../secrets" uses the directory /srv/app/secrets`. The setting behind `--secrets-dir`,
`MOUNTED_SECRETS_DIRECTORIES`, takes only absolute paths without `..` when set in a file or in code, since its value
may come from outside the program; see the [security model](../documentation/src/site/markdown/security-model.md).

## Shell completion

Generate shell completion dynamically (bash, zsh, fish if supported by picocli):

```bash
# Load completion for the current shell session
source <(mconfig __complete bash)
```

Packaging also generates a completion artifact at `mConfigTools/target/completions/mconfig.bash`.
To include additional names in that artifact, build with:

```bash
mvn -pl mConfigTools -am package -Dmconfig.completion.names=mconfig
```

## Debian package (jar + wrapper)

Build the `.deb` (includes jar, wrappers, and bash completion):

```bash
mvn -pl mConfigTools -am package
```

Install locally:

```bash
sudo dpkg -i mConfigTools/target/*.deb
```

The package installs:
- `/usr/bin/mconfig`
- `/usr/share/mconfig/mConfigTools.jar`
- `/usr/share/bash-completion/completions/mconfig`

-------
Dependencies:
- Java 11
- mConfig, of course
- picocli
- SnakeYAML (YAML files and YAML output)
- Jackson 3 (JSON files, TOML output)
- slf4j 

