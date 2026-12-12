# mConfig JPMS Maven Starter

## Quick Start

1. Copy files to new folder.
2. Run:
   ```
   mvn clean compile exec:java
   ```
   (Maven downloads mConfig modules; compiler handles JPMS.)

3. Expected output: Same as Maven minimal.

## Key Differences
- `mConfigBasic` dep: the individual modules, each a JPMS module. (`mConfigBasicBinary` is for the class path only.)
- `module-info.java` with correct `requires`. Storages and formats need no `requires`: JPMS service binding adds
  them from the module path.

## Run on the module path (optional)
`exec:java` runs the program on the class path. To run it as a module:
```
mvn -q dependency:build-classpath -Dmdep.outputFile=cp.txt
java --module-path "target/classes:$(tr ':' '\n' < cp.txt | grep -v '\.pom$' | paste -sd:)" \
     -m com.example.starter/com.example.starter.Main
```
(The `grep` drops the `mconfigbasic` POM, which is not a module.)

## Logging & Customize
See Maven README.

Proves no `IllegalAccessError`!