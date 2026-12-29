---
description: "Read passwords, keys and tokens with getSecret() and SecretValue, mark secrets in schemas, choose storages, and keep secrets out of exports."
---
# 3.7 Handling Secrets

mConfig provides a secure way to handle sensitive information like passwords and keys.

## Background
For the security philosophy and rationale behind secrets handling, see [Secrets Concept](secrets-concept.md).

## Retrieving Secrets
The `getSecret(key)` method returns a `SecretValue` object, which provides safe access to the sensitive data.

```java
SecretValue dbPassword = cfg.getSecret("database/password");
if (dbPassword != null)
    {
    char[] passwordChars = dbPassword.getChars(); // a copy, owned by you
    try
        {
        // use passwordChars ...
        }
    finally
        {
        java.util.Arrays.fill(passwordChars, '\0'); // wipe your copy
        dbPassword.erase();                          // zero the library-side buffer
        }
    }
```

`getChars()` returns a new array that you own: `erase()` wipes the `SecretValue`'s own buffer, not the copies it
gave you. Wipe yours in `finally`. `getValue()` may return the internal array: don't modify it, and don't keep it
beyond use.

### Text or bytes
A `SecretValue` has two views:

- **`getChars()`** gives the text, decoded as UTF-8. Use it for passwords and tokens. For secrets read from files,
  mounted Kubernetes Secret volumes and declared secret directories (Docker, Compose and Podman secrets, systemd
  credentials), it drops **one** trailing line end (`\n` or `\r\n`): `echo "pw" > file` and most editors add one,
  and it is not part of the password. `getString()` on such an entry gives the same text.
- **`getValue()`** gives the bytes exactly as the source holds them, a trailing line end included. Use it for binary
  secrets such as key files and certificates, where every byte counts.

Other sources (Vault, AWS Secrets Manager, environment variables, the Kubernetes API) return the text as stored.
A Secret created with `kubectl create secret --from-file` keeps the line end of its file when read through the
Kubernetes API.

## Schema Integration
To ensure an entry is treated as a secret, set `"SECRET": true` on its entry in your `ConfigSchema`.

```json
[
  {
    "KEY": "database/password",
    "TYPE": "STRING",
    "DESCRIPTION": "Database connection password",
    "SECRET": true
  }
]
```

A schema file is a JSON **array of entry objects**, each carrying its own `KEY`. An object keyed
by configuration key — `{"database/password": {...}}` — parses to an *empty* schema without
raising an error, so the entry would silently not be protected.

> **Warning:** `"FLAGS": ["SECRET"]` does **not** mark an entry as secret. The flag is stored but
> never consulted; all secret handling reads the separate `SECRET` property. Use `"SECRET": true`.
> Since 0.9.0, a schema that uses the flag without `"SECRET": true` is refused, naming the entry
> (0.8.15 to 0.8.17 logged a WARNING). See [Which markers are enforced today](configuration-schemas.md#which-markers-are-enforced-today).

Note the difference between a secret and merely sensitive data: `SECRET` is for cryptographic
secrets and passwords, while `SENSITIVE` marks information that must not leak into view, such as
personal data under GDPR. Most secrets are also sensitive, but not the other way round. See
[Secret and Sensitive](secrets-concept.md#secret-and-sensitive). `SENSITIVE` is defined but
not yet enforced, so do not rely on it for compliance today.

When an entry is marked as a secret:
- It is automatically redacted in logs and `toString()` calls.
- `getSecret()` returns it as a `SecretValue`, a byte buffer you can wipe with `erase()`, instead of a `String`.
- **Wiping**: when the configuration is closed, the in-memory, environment-variable, Vault, AWS
  and Kubernetes layers zero the buffers holding the secret. Layers read from files do not yet
  (planned for 0.9.5). See [Memory wiping](secrets-concept.md#memory-wiping).

mConfig prevents accidental disclosure; it does not protect secrets from anyone who can read the
memory of the process. See
[What mConfig protects against, and what not](security-model.md#what-mconfig-protects-against-and-what-not).

## Storage Considerations

mConfig limits how secrets are exposed inside the application; it does not make the underlying storage secure.

- **Secure Stores**: Prefer HashiCorp Vault, AWS Secrets Manager, or Kubernetes Secrets for production credentials. These provide encryption-at-rest and access auditing.
- **Non-Secure Stores**: If you store a secret in the **Windows Registry**, **Environment Variables**, or **Plain Text Files**, mConfig will still treat it as a secret *inside the application* (redacting it, allowing erasure), but the data remains as secure as the storage itself (e.g., Registry ACLs or OS user permissions).

Secrets stored in plain-text files are a legitimate setup: their protection is who may read the
file. When mConfig writes to such a file (`put()`, `mconfig set`), the secrets in it stay intact.

### Kubernetes: mount Secrets as volumes, not as environment variables

The kubelet never updates an environment variable filled from a Secret (`env.valueFrom.secretKeyRef`, `envFrom`):
a rotated Secret reaches the process only after a pod restart. Environment variables are also inherited by child
processes and visible in `/proc/<pid>/environ` and crash reports. A mounted Secret volume is updated in place.
So mount each Secret at its configuration's directory; mConfig reads it as `<secrets dir>/<config>/<key>`, one file
per key, every entry secret (since 0.9.0; change detection for mounted Secrets from 0.9.1):

```yaml
volumeMounts:
  - name: network-secrets
    mountPath: /etc/secrets/network      # configuration "network"
    readOnly: true
volumes:
  - name: network-secrets
    secret:
      secretName: demo-app-db            # key db.password -> getSecret("db.password")
```

Layout, nested keys, edge cases and the size limit: `mConfigSourceMountedSecrets` README. A mount is no harder to
tamper with than an environment variable (whoever edits the pod spec can mount any Secret of the namespace); what
improves is where the value comes from: the Secret object, often synced from Vault by an operator, not a literal in
the pod spec.

## Secrets in Exports and Tool Output

Secret values never leave their storage except into the application itself. The rules and their
rationale are in [Where secret values may appear](secrets-concept.md#where-secret-values-may-appear);
in practice:

- **`ConfigMapper.saveTo()`** writes every entry except secrets. The omitted keys are reported as a
  WARNING event with detail code `EXPORT_SECRETS_OMITTED`:

  ```java
  mapper.saveTo(config, Paths.get("export.json"));
  config.getEvents().stream()
        .filter(e -> "EXPORT_SECRETS_OMITTED".equals(e.getDetailCode()))
        .forEach(e -> System.err.println(e.getMessage()));   // names the keys, never the values
  ```

- **The `mconfig` CLI** shows `[REDACTED]` instead of a secret value in every command and output
  format; key, scope and source stay visible. `mconfig get` also reports `Secret: yes`
  (`"secret": true` in JSON, YAML and TOML).
- **Reveal a single value** on explicit request:

  ```bash
  mconfig mycompany:myapp:database get password --reveal
  ```

- **`ConfigUtil.copyPrefixedEntriesToJavaProperties()`** and
  **`copySchemaDefinedEntriesToJavaProperties()`** copy secrets in plain text by design, for
  in-process hand-over to legacy interfaces such as database drivers. Do not log, store or export
  the resulting `Properties`.

## Binary Secrets and Crypto Libraries
mConfig seamlessly integrates with JCE and other crypto libraries. You can store raw key bytes as `BYTES` entries and retrieve them as `SecretValue`.

```java
// Retrieving a private key
SecretValue privKeySecret = cfg.getSecret("server/privateKey");
byte[] keyBytes = privKeySecret.getValue();

// Reconstruct the key using JCE
KeyFactory kf = KeyFactory.getInstance("RSA");
PrivateKey privKey = kf.generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
```

## Where secrets come from

A secret is either marked in the schema (`"SECRET": true`) for an entry from any storage, or
delivered by a source that knows it is secret.

The second kind comes from a **secret store** (often called a *secrets provider*): an external system that keeps
secrets and controls access to them, such as Vault, AWS Secrets Manager or Kubernetes. mConfig reaches it through a
**connector** module: the secret store guards the secret, and mConfig asks it over its protocol (*mediated access*).
With *direct access*, mConfig reads the secret itself, with no external system, library or protocol in between:
mounted Kubernetes Secret volumes today, Java KeyStore / PKCS#12 files and encrypted values later in 0.9.x.
Technically there are two ways a module delivers secrets.

**1. Whole configurations, as a storage.** This is how mConfig's connectors work today. Vault
(`mconfigsourcevault`), AWS Secrets Manager (`mconfigsourceawssecretsmanager`) and Kubernetes
(`mconfigsourcekubernetes`, `mconfigsourcekubernetesfabric8`; Secrets through the API and as mounted volumes, see
[above](#kubernetes-mount-secrets-as-volumes-not-as-environment-variables)) are storages like the filesystem one:
add the module, configure it in its bootstrap configuration (`vault.properties`, `aws.properties`,
…; see each module's README), and its entries take part in the scope hierarchy. Entries from
Vault, AWS Secrets Manager and Kubernetes Secrets, read through the API or mounted, arrive marked secret; Kubernetes
ConfigMaps do not.

- They are **opt-in**: neither `mconfigbasic` nor `mconfigstandard` contains them. Add the
  dependency explicitly (the Kubernetes modules bring `mconfigsourcemountedsecrets`, for the mounted volumes, along).
- Vault and AWS Secrets Manager sources default to the `CLOUD` scope. Their source builders take
  another scope (`VaultSource.configured().path(...).scope(...)`, then `addSource(...)`).
- **POLICY**: a source the application registers at `POLICY` scope fails in productive mode unless
  `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code. See
  [POLICY locations registered by the application](config-features.md#policy-locations-registered-by-the-application).

**2. Single secrets on request, as a secret access.** Core defines the interface `ConfigSecretAccess` (since 0.9.1;
`ConfigSecretsProvider` in 0.9.0); its instances (one per connection, account, keyring or key store file) implement
`ConfigSecretAccessInstance`. It suits places that hand out individual secrets on request: an OS credential store, a
KMS or an HSM (mediated), or a key store file (direct). No module of mConfig uses it yet; the first are planned for
0.9.8/0.9.9 (OS credential stores, Java KeyStore / PKCS#12). Until then it is for your own or third-party
implementations.
- A module announces its secret access in its descriptor (`.secretAccess(id, category, supplier)`) and depends on
  `mconfigsecrets` (part of `mconfigbasic`). `mConfigSecrets` presents each secret access as a storage provider, so
  its instances start, share, rank within a scope by category, report events and close with the factory like those of
  any storage. Without `mConfigSecrets` on the class path a secret access is refused with a WARNING and a
  `SOURCE_UNAVAILABLE` event (detail code `SECRETS_ADAPTER_MISSING`).
- An application adds an instance with
  `builder.addSource(SourceSpec.of(scope, StorageInstanceSpec.builder("<accessID>").parameter(...).build(), null))`
  (the handle is not used for a secret access), or takes the default instances the module offers. Credentials in
  the spec are passed as `SecretValue`; the factory erases them at close.
- A default instance is read at one scope, taken from the category the module declares: `SECRET_STORE_LOCAL` (an OS
  credential store) at `USER`, `SECRET_STORE_SHARED` (a remote secret manager) at `CLOUD`. A secret access may choose
  another scope, per instance, by overriding `defaultScope(spec, category)`. For any other category a default
  instance gets no location (WARNING) and is read only where the application adds it. Setting the scope in the
  bootstrap configuration is planned for 0.9.3.
- Lookups are per configuration name (`lookup(configName, key)`). "Absent" (null) and "unavailable" (an exception)
  are different results; a failed lookup or listing is reported as `SOURCE_UNAVAILABLE` (detail code
  `SECRET_ACCESS_UNAVAILABLE`; `SECRETS_PROVIDER_UNAVAILABLE` in 0.9.0), not treated as absent. Whether lower layers
  then supply the value is a policy; failing closed is planned for 0.9.5.
- Instances are read-only unless they say otherwise: writing to one that is not writeable gives `NOT_WRITEABLE`.
  Locations name secret access and instance (`keychain@login`, URI `mconfig-secrets:/<instance>/<key>`).
- An instance should return a new `SecretValue` per request, so that `erase()` by the caller does not wipe its
  stored value.
- Planned for later 0.9.x: a `getKey()` handle and references to secrets.

The earlier interface `ConfigSecretsProviderInterface`, `addSecretsProvider()`, `setSecretsProviderConfig()` and the
settings `SECRETS_PROVIDER_ID`, `SECRETS_PROVIDER_CONFIG` and `ADDITIONAL_SECRETS_PROVIDERS` are removed in 0.9.0
(see [Migrating to 0.9](migrating-to-0-9.md)). Rule for module authors: whole configurations go into the storage
SPI, single secrets on request into the secret access interface; either can serve direct or mediated access.
