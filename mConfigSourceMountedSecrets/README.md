<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceMountedSecrets",
  "description": "mConfig storages for directories a platform mounts into the container: secret directories with one file per key (Kubernetes Secret volumes), and mounted configuration directories.",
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
  "keywords": "kubernetes-secrets, secret-volumes, mounted-config, secret-rotation"
}
</script>
-->

# mConfigSourceMountedSecrets

Storages for directories that a platform mounts or renders into the container (since 0.9.0):

- `SecretDirectoryStorage`: secret directories, **one file per key**, e.g. Kubernetes Secret volumes. Category
  `SECRET_STORE_LOCAL`; every entry is secret by source, no schema needed.
- `MountedDirectoryStorage`: configuration directories read through the format modules, e.g. Kubernetes ConfigMap
  volumes. Category `DEPLOYMENT`. (Moved here from `mConfigSourceFilesystem`.)

This module contributes no storage itself. Platform modules contribute these storages under their own IDs and name
the directories: the Kubernetes modules as `kubernetes-secret-mounts` (key `secretsDirs` of their bootstrap
configuration `kubernetes`, default `/etc/secrets`) and `kubernetes-mounts` (`configDirs`, default `/etc/config`), both at `SESSION`
scope. Add the Kubernetes module; it brings this one along.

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
  file). mConfig reads mounted directories natively; letting an environment variable choose which file is read is a
  security risk, and it would be hidden "magic". If you need it, send a request; it could come behind a setting.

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
