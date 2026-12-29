<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceMountedSecrets",
  "description": "mConfig storages for directories a platform mounts into the container: secret directories with one file per key (Kubernetes Secret volumes; Docker/Compose and Podman secrets and systemd credentials, declared by the application), and mounted configuration directories.",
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
  "keywords": "kubernetes-secrets, secret-volumes, docker-secrets, podman-secrets, systemd-credentials, mounted-config, secret-rotation"
}
</script>
-->

# mConfigSourceMountedSecrets

Storages for directories that a platform mounts or renders into the container (since 0.9.0):

- `SecretDirectoryStorage`: secret directories, **one file per key**, e.g. Kubernetes Secret volumes. Category
  `SECRET_STORE_LOCAL`; every entry is secret by source, no schema needed.
- `MountedDirectoryStorage`: configuration directories read through the format modules, e.g. Kubernetes ConfigMap
  volumes. Category `DEPLOYMENT`. (Moved here from `mConfigSourceFilesystem`.)

Platform modules contribute these storages under their own IDs and name the directories: the Kubernetes modules as
`kubernetes-secret-mounts` (key `secretsDirs` of their bootstrap configuration `kubernetes`, default `/etc/secrets`)
and `kubernetes-mounts` (`configDirs`, default `/etc/config`), both at `SESSION` scope. Add the Kubernetes module; it
brings this one along.

For platforms without a module of their own (Docker/Compose, Podman, systemd), this module contributes the storage
`declared-secrets` (since 0.9.2): the secret directories the application names in `MOUNTED_SECRETS_DIRECTORIES`. See
[Declared secret directories](#declared-secret-directories-docker-compose-podman-systemd). The module is part of
`mconfigstandard`; it does nothing until that setting is set.

## Why mounts, not environment variables, for secrets

The kubelet never updates an environment variable set from a Secret (`env.valueFrom.secretKeyRef`, `envFrom`); a
rotated Secret reaches the process only after a pod restart. A mounted Secret volume is updated in place (an atomic
switch of its `..data` link, usually within about a minute). Environment variables are also inherited by child
processes and visible in `/proc/<pid>/environ` and crash reports. Kubernetes itself recommends files for secrets.
Exception: a volume mounted with `subPath` is never updated.

## Layout and keys

`<secrets directory>/<config>/<key>`: one directory per configuration, one file per key. The path below the
configuration's directory **is** the key, unchanged: directory levels become `/` levels, dots stay literal.

| File                                          | Configuration | Key                       |
|-----------------------------------------------|---------------|---------------------------|
| `/etc/secrets/network/db.password`            | `network`     | `db.password`             |
| `/etc/secrets/network/db/password`            | `network`     | `db/password`             |
| `/etc/secrets/network/auth/oauth/client-secret` | `network`   | `auth/oauth/client-secret` |

`db.password` and `db/password` are different keys; your schema decides which one the application reads. A
Kubernetes Secret key cannot contain `/`, so a plain Secret volume gives flat keys; nested keys come from
`items[].path`:

```yaml
# flat: key db.password
volumes:
  - name: network-secrets
    secret:
      secretName: demo-app-db          # has the key db.password
containers:
  - volumeMounts:
      - name: network-secrets
        mountPath: /etc/secrets/network
        readOnly: true
---
# nested: key db/password
volumes:
  - name: network-secrets
    secret:
      secretName: demo-app-db
      items:
        - key: db.password
          path: db/password
```

Before 0.9.0, Secret volumes were read like configuration files (`/etc/secrets/network.properties`); that form is no
longer read for secrets.

## Values

- **Bytes unchanged**: `getSecret(key).getValue()` returns the file exactly as written (binary key stores such as
  `.p12` or `.der` must not be altered). The **text view** (`getString()`, `getChars()`) drops at most one trailing
  `\n` or `\r\n`, which `echo` and most editors add.
- **No format parsing**: a file is one value, never parsed. A whole configuration file stored in a Secret (key
  `application.yaml`) is one entry `application.yaml`. Format layers would hold secrets as plain entries, and parse
  errors can quote content.
- Extensions are part of the key (`tls.crt`, `ca.crt`); the schema `TYPE` decides text or bytes.
- Values are wiped from memory when the factory closes.

## Edge cases handled

Content and layout of a mount are outside data, so the storage reads defensively. Each refusal gives a WARNING naming
the file (never its content) and a `SOURCE_UNAVAILABLE` event with the detail code in brackets.

- **Sorted traversal**, by code point: listings, events and logs are reproducible.
- **Kubelet internals** (`..data`, `..<timestamp>`, `..data_tmp`; every name starting with `..`) are skipped at
  every level. All other names are read, dot names included: the Secret type `kubernetes.io/dockerconfigjson` has
  the key `.dockerconfigjson`.
- **Links** are followed only if they resolve inside the mount, as the kubelet's do. A link leading outside (e.g. to
  `/etc/shadow`) is refused (`MOUNTED_SECRETS_LINK_OUTSIDE_MOUNT`). Link cycles and nesting deeper than 16 levels
  are refused (`MOUNTED_SECRETS_LINK_CYCLE`).
- **Regular files only**: FIFOs (reading one blocks forever), sockets and device files are skipped
  (`MOUNTED_SECRETS_NOT_REGULAR_FILE`). Unreadable files are skipped (`MOUNTED_SECRETS_UNREADABLE`); names with
  control characters too (`MOUNTED_SECRETS_UNSAFE_NAME`).
- **Empty files** are empty values (Kubernetes allows empty values).
- **Collisions**: none within one directory, as the mapping is lossless (no extension stripping, no parsing).
  Across layers, layer order decides per key, as everywhere.
- **Size limit** `MOUNTED_SECRETS_MAX_VALUE_SIZE`: 1 MiB per value, **lowering only**. Runtime settings and the
  component file may lower it; a value above 1 MiB is ignored with a WARNING, even from code. The limit is enforced
  while reading; a larger value is refused as a whole (`MOUNTED_SECRETS_VALUE_TOO_LARGE`), its buffer wiped.
  Reference limits of secret stores: AWS Secrets Manager and GCP Secret Manager 64 KiB, Azure Key Vault 25 KiB,
  HashiCorp Vault 512 KiB to 1 MiB (by storage backend), Kubernetes Secret 1 MiB.

## Deliberately not supported

- **The `_FILE` convention** (`POSTGRES_PASSWORD_FILE=/run/secrets/...`, an environment variable naming a secret
  file). Letting an environment variable choose which file is read is a security risk, and it would be hidden
  "magic". The native alternative is a declared secret directory: the application names `/run/secrets` in
  `MOUNTED_SECRETS_DIRECTORIES`, see below.

## Declared secret directories: Docker/Compose, Podman, systemd

Since 0.9.2. The application declares the directories in the setting `MOUNTED_SECRETS_DIRECTORIES` (a list), in
code or in its component file `.config/<company>/<app>/mconfig.properties`. The storage `declared-secrets` reads
them; it is active only when the list is not empty. Every value read is a secret (`getSecret()`, `[REDACTED]` in
output), with no schema needed. No Kubernetes module is involved.

| Entry                         | Layout                                                                               |
|-------------------------------|--------------------------------------------------------------------------------------|
| `[SCOPE:]DIR`                 | one subdirectory per configuration: `DIR/<config>/<key>`, as Kubernetes Secret volumes |
| `[SCOPE:]CONFIG=DIR`          | flat: every file of `DIR` is a key of configuration `CONFIG`                          |
| `[SCOPE:]CONFIG=DIR/PREFIX*`  | flat, only the files whose names start with `PREFIX`; the prefix is removed from the key |

- **Scope** `SESSION` unless given, as the deployment supplies these files like environment variables. Within
  `SESSION` the secret store ranks above environment variables, so a secret file hides an environment variable of the
  same key, and any `HOST` or `USER` file. `POLICY:` is refused outside test mode unless
  `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code.
- **Only absolute paths.** Relative paths, `..` segments and a `*` anywhere but at the end are refused with a WARNING:
  the working directory must not choose a secret source.
- **Prefix**: a single trailing `*`, as systemd's `ImportCredential=` uses it. `admin=/run/secrets/admin_*` reads
  `admin_password` as key `password` of configuration `admin`; the rest of the name stays unchanged. Files that do
  not match belong to other configurations and are ignored without a warning. A file named exactly like the prefix
  has no key and is ignored.
- **Missing directory**: a declared directory that is missing or unreadable at start gives a WARNING and a
  `SOURCE_UNAVAILABLE` event (`MOUNTED_SECRETS_DIRECTORY_MISSING`) and is not used. These platforms create the
  directory before the process starts; a directory that appears later is not picked up.
- The reading rules of the section [Edge cases handled](#edge-cases-handled) apply unchanged (links, size limit,
  regular files only, `..` names skipped).

```properties
# .config/acme/shop/mconfig.properties
MOUNTED_SECRETS_DIRECTORIES=admin=/run/secrets/admin_*,db=/run/secrets/db_*
```

```java
ConfigFactoryBuilder.create("acme", "shop")
        .setFeature(MountedSecretsFeatures.DIRECTORIES, List.of("admin=/run/secrets/admin_*", "db=/run/secrets/db_*"))
        .build();
```

**Docker Compose** mounts each file secret at `/run/secrets/<name>`, flat. Name the secrets with a prefix per
configuration, or give each an absolute `target:` (the Compose specification allows "absolute path of the file if an
alternate location is required") and use the per-configuration layout:

```yaml
services:
  shop:
    secrets:
      - admin_password                       # /run/secrets/admin_password -> admin=/run/secrets/admin_*
      - source: db_password
        target: /run/shop-secrets/db/password # -> /run/shop-secrets (DIR/<config>/<key>)
secrets:
  admin_password:
    file: ./secrets/admin_password.txt
  db_password:
    file: ./secrets/db_password.txt
```

**Podman**: `podman run --secret admin_password ...` mounts `/run/secrets/admin_password`; with
`--secret db_password,target=/run/shop-secrets/db/password` an absolute target, as above.

**systemd credentials**: the service manager places them in `$CREDENTIALS_DIRECTORY`, which is
`/run/credentials/<unit>`. `LoadCredential=password:/etc/shop/admin-password` gives the file `password`;
`LoadCredential=admin:/etc/shop/admin/` gives one file `admin_<file>` per file of that directory, which fits the
prefix rule directly:

```ini
# shop.service
[Service]
LoadCredential=admin:/etc/shop/admin/
LoadCredential=db:/etc/shop/db/
```

```properties
MOUNTED_SECRETS_DIRECTORIES=admin=/run/credentials/shop.service/admin_*,db=/run/credentials/shop.service/db_*
```

**Why nothing is detected automatically, and why not through an environment variable.** `/run/secrets` and
`$CREDENTIALS_DIRECTORY` say nothing about which configuration a file belongs to, and a directory that happens to
exist must not become a secret source. The setting comes from code or the component file. It comes from the
environment (`MCONFIG_RUNTIME_MOUNTED_SECRETS_DIRECTORIES`) only if the application delegates runtime settings in code
(`ALLOW_MCONFIG_RUNTIME_SETTINGS`), which is the application's decision to trust whoever starts the process. Without
that, no environment variable can declare a directory, for the same reason as the `_FILE` convention above.

**Rotation, per platform.** The change check works as described under [Rotation](#rotation); in a flat directory with
a prefix, only the matching files count. What the process can see depends on the platform:

| Platform                       | A changed secret reaches the running process                                                       |
|--------------------------------|------------------------------------------------------------------------------------------------------|
| Docker Compose, file secret    | a bind mount of a single file: an in-place write on the host is seen; a replacement by rename (most editors, `mv`) only after a restart |
| Docker Swarm, Podman secrets   | not changed in a running container; after a restart                                                  |
| systemd credentials            | copied at unit start; after a restart                                                                |
| Kubernetes Secret volume       | yes, through the `..data` switch (the Kubernetes module's storage, or a declared directory)          |

**CLI**: `mconfig ... --secrets-dir admin=/run/secrets/admin_*` declares a directory for one call (repeatable; a
relative path is made absolute, as with `-P`). `show` prints `[REDACTED]`, `get --reveal` the value, `search-paths`
lists the directory, and a missing one as "declared, not used".

## Rotation

Since 0.9.1 a rotated Secret is seen while the program runs. At every change check (`UPDATE_CHECK_FREQUENCY_MS`,
default 2 s) mConfig looks at the `..data` link the kubelet swaps on rotation (or, without it, at the files' names,
sizes and modification times; contents are not read for this), reads the directory anew if it changed, and tells
subscribers (`subscribeToUpdates`). Before 0.9.1 a rotated value was seen only after a restart.

## Comparison with other libraries

Other libraries that read a directory with one file per key, as checked against their sources in December 2026
([Spring Boot `ConfigTreePropertySource`](https://github.com/spring-projects/spring-boot/blob/main/core/spring-boot/src/main/java/org/springframework/boot/env/ConfigTreePropertySource.java),
[documentation](https://docs.spring.io/spring-boot/reference/features/external-config.html);
[SmallRye `FileSystemConfigSource`](https://github.com/smallrye/smallrye-config/blob/main/sources/file-system/src/main/java/io/smallrye/config/source/file/FileSystemConfigSource.java)).
To be revisited for a general comparison page in the documentation.

| | Spring Boot `configtree:` | SmallRye Config / Quarkus | mConfig |
|---|---|---|---|
| Subdirectories | read (up to depth 100) | not read ("nested directories are not supported") | read |
| Key mapping | directory levels and dots both become `.` (lossy) | file name; lookup also tries the name with other characters as `_`, and upper case | path below the config directory, unchanged (lossless) |
| Collisions | possible (`db.password` and `db/password` give the same name); silently, the file found last wins, in unspecified order | none (flat) | none within a directory; across layers, layer order decides |
| Trailing newline | kept; optional trim (`AUTO_TRIM_TRAILING_NEW_LINE`) for single-line values only | one trailing newline dropped | one dropped in the text view; bytes unchanged |
| Size limit | none | none | 1 MiB, lowering only |
| Rotation | scanned once; contents cached, unless the `ALWAYS_READ` option reads the file on every access | read once | noticed while running (the kubelet's `..data` swap), subscribers told |

Key-value stores such as Consul, etcd and Vault are not directory readers and are not compared here.
