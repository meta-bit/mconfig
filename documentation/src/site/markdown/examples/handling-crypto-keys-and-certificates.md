---
description: "Store and read RSA keys and X.509 certificates with mConfig as SecretValue, in DER or PEM form, using JCE and BouncyCastle."
---
# Handling Cryptographic Keys and Certificates with mConfig

mConfig supports storing and retrieving cryptographic material (keys, certificates) securely using `SecretValue`. 
Binary data (DER) is stored as `BYTES` entries marked as `SECRET` in schemas. 
PEM can be stored as `STRING` or `BYTES` and parsed with BouncyCastle.

**Note**: Sensitive data is redacted in logs. Use `SecretValue.erase()` after use.

## 1. Prerequisites

- **JCE**: Included in JDK.
- **BouncyCastle** (optional, for PEM/EC/FIPS): Add to classpath:
  Maven:
  ```xml
  <dependency>
    <groupId>org.bouncycastle</groupId>
    <artifactId>bcprov-jdk18on</artifactId>
    <version>1.78</version>
  </dependency>
  ```
  Gradle:
  ```gradle
  implementation 'org.bouncycastle:bcprov-jdk18on:1.78'
  ```
- Mark schema entries with `"SECRET": true`. The schema file is an array of entry objects:
  ```json
  [
    {
      "KEY": "keys/rsa/private",
      "TYPE": "BYTES",
      "SECRET": true
    },
    {
      "KEY": "certs/server",
      "TYPE": "BYTES",
      "SECRET": true
    }
  ]
  ```
  `"FLAGS": ["SECRET"]` does not mark an entry as secret (see
  [Handling Secrets](../handling-secrets.md)). The schema has no field for the kind of secret;
  pass the `SecretType` when storing the value, as shown below.

## 2. Setup ConfigFactory

```java
String schemaJson = ...; // the JSON array shown above
ConfigFactory factory = ConfigFactoryBuilder.create("mycompany", "myapp").build();
factory.addConfigSchema("crypto", schemaJson); // throws ConfigCheckedException
Configuration config = factory.getConfig("crypto");
```

`ConfigSchema.fromJSON(String, ConfigFactoryInstanceContext)` needs the factory-internal context and is
not meant for application code; `addConfigSchema()` parses the JSON in the factory's context.

Instead of specifying the schema programmatically, you can also 
place the schema file in the respective resource directory within the jar/classpath,
as `.config/mycompany/myapp/crypto.mconfig-schema.json`
(separate folders below "main" for production, below "test" for integration tests.)

## 3. Generate and Store RSA Keypair (JCE)

Since 0.9.2, `config.put(key, SecretValue, scope)` writes a secret value. The entry is secret by its source, with or
without a schema, and keeps its `SecretType`. mConfig stores a copy, so you may `erase()` your own value right after the
call.

> **Status (0.9.2):** binary values (DER bytes, secret or not) cannot be stored in **files** yet: the text formats
> (`.properties`, INI, TOML, YAML, JSON) write them as UTF-8 text, which garbles bytes that are not valid UTF-8. In
> memory (`RUNTIME`) they work. For files, store the PEM form as text (section 7); the lines marked
> `NOT FOR FILES YET` below show the intended use.

```java
import java.security.*;

// Generate
KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
kpg.initialize(2048);
KeyPair kp = kpg.generateKeyPair();

// DER bytes
byte[] privDer = kp.getPrivate().getEncoded();
byte[] pubDer = kp.getPublic().getEncoded();

// Store as SecretValue: in memory, for this run
SecretValue privSecret = new BasicSecretValue(privDer, SecretType.PRIVATE_KEY); // copies privDer
config.put("keys/rsa/private", privSecret, ConfigScope.RUNTIME);
privSecret.erase();               // mConfig keeps its own copy
java.util.Arrays.fill(privDer, (byte) 0);

// To a file in USER or HOST scope  -- NOT FOR FILES YET, see the status note above
// config.put("keys/rsa/private", new BasicSecretValue(privDer, SecretType.PRIVATE_KEY), ConfigScope.USER);
// config.put("keys/rsa/public", pubDer, ConfigScope.USER);
```

## 4. Read DER Private Key (JCE)

```java
SecretValue privSecret = config.getSecret("keys/rsa/private");
if (privSecret != null) 
    {
    byte[] derBytes = privSecret.getValue();
    KeyFactory kf = KeyFactory.getInstance("RSA");
    PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(derBytes);
    PrivateKey privateKey = kf.generatePrivate(keySpec);
    privSecret.erase(); // Secure wipe
    }
```

## 5. Generate and Store Self-Signed X.509 Certificate (BouncyCastle)

```java
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.cert.*; // etc.
// ...
Security.addProvider(new BouncyCastleProvider());

KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA", "BC");
kpg.initialize(2048);
KeyPair kp = kpg.generateKeyPair();

long now = System.currentTimeMillis();
X500Name issuer = new X500Name("CN=TestCA");
BigInteger serial = BigInteger.valueOf(now);
Date notBefore = new Date(now - 5000);
Date notAfter = new Date(now + 365L * 24 * 3600 * 1000);

ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").setProvider("BC").build(kp.getPrivate());
X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(issuer, serial, notBefore, notAfter, issuer, kp.getPublic());
X509CertificateHolder holder = builder.build(signer);
X509Certificate cert = new JcaX509CertificateConverter().setProvider("BC").getCertificate(holder);

byte[] certDer = cert.getEncoded();
config.put("certs/server", new BasicSecretValue(certDer, SecretType.CERTIFICATE), ConfigScope.RUNTIME);
// to a file  -- NOT FOR FILES YET, see the status note in section 3
// config.put("certs/server", new BasicSecretValue(certDer, SecretType.CERTIFICATE), ConfigScope.USER);
```

## 6. Read X.509 Certificate (JCE)

```java
SecretValue certSecret = config.getSecret("certs/server");
if (certSecret != null)
    {
    byte[] derBytes = certSecret.getValue();
    CertificateFactory cf = CertificateFactory.getInstance("X.509");
    X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(derBytes));
    certSecret.erase();
    }
```

## 7. PEM Handling (BouncyCastle)

### Generate PEM Private Key

```java
import org.bouncycastle.util.io.pem.PemWriter;
import org.bouncycastle.openssl.PEMEncryptedKeyPair;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter; // Simpler

try (StringWriter sw = new StringWriter(); JcaPEMWriter pemWriter = new JcaPEMWriter(sw)) {
    pemWriter.writeObject(kp.getPrivate());
    String pem = sw.toString();
    config.put("keys/rsa/private.pem", pem, ConfigScope.USER); // STRING
}
```

### Read PEM Private Key

```java
SecretValue pemSecret = config.getSecret("keys/rsa/private.pem"); // mark the entry "SECRET": true in the schema
char[] pemChars = pemSecret.getChars(); // a copy, owned by the caller: wipe it as well
try (PEMParser pemParser = new PEMParser(new CharArrayReader(pemChars)))
    {
    Object obj = pemParser.readObject();
    if (obj instanceof PEMKeyPair)
        {
        PEMKeyPair pemPair = (PEMKeyPair) obj;
        JcaPEMKeyConverter conv = new JcaPEMKeyConverter().setProvider("BC");
        PrivateKey privKey = conv.getPrivateKey(pemPair.getPrivateKeyInfo());
        }
    }
finally
    {
    java.util.Arrays.fill(pemChars, '\0');
    pemSecret.erase();          // zero the library-side buffer
    }
```

## 8. Writing to Specific Scopes/Dirs

mConfig writes to OS-standard paths:
- **USER**: `~/.config/<company>/<app>/crypto` (JSON/TOML/etc.)
- **HOST**: `/etc/opt/<company>/<app>/crypto` (Linux; admin req'd)

Use `config.put(key, value, scope)`.

## Tips
- Use `SecretType.PRIVATE_KEY`, `CERTIFICATE` for typing.
- Tests: integrationtestSecretsBC/JCE verify roundtrip.
- Prod: Rotate keys via CLI `mconfig set --scope USER`.

See [../design.md](../design.md) for more.
