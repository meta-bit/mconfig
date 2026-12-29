---
description: "Write configuration values with mConfig: choose the target scope, understand write priorities, and know each file format's caveats when writing."
---
# 3.1 Writing Configurations

Most of the time, we just read configs from software. After all, they are how
software gets told where to find things and how to behave.

But if you want to make things more comfortable, you'd also want to write 
configs. 

One main difference from reading is that it is less automatic; it can't be.
When writing a config, you must specify the Scope. Otherwise, we'd have the
writes all over the place, users overwriting each other's settings, and so on.

So, you specify which Scope you are about to write: in the call, `put(key, value, scope)`, or for a key in its
schema, `WRITE_SCOPE`, which a `put(key, value)` without a scope then uses. Without either, a `put(key, value)`
currently goes to the highest-priority scope, POLICY, and is normally refused; which scope it should use is decided
for 0.9.4. Until then, always name the scope or give the key a `WRITE_SCOPE`.


## Writing Priorities
mConfig follows the "principle of least surprise" when writing to a scope:
1. **Priority 1**: If an entry for the key already exists in a writeable layer within the scope, that entry is updated.
2. **Priority 2**: If the key is new, it is added to the highest-priority writeable layer already available in the scope.
3. **Priority 3**: Only if no writeable layers exist is a new configuration file/storage created.

What's half-automatic is the format and location. We can use the hierarchy used
for reading in writing as well, and we have a default format preference list.

But for your specific project, conventions may be different.

## When a write is refused

A write stays in the scope you name; it is never moved to another one. If nothing in that scope is writable (no
writable layer, and no location where the configuration could be created), `put()` throws a `ConfigException`, and
mConfig records a WARNING event `REFUSED_NOT_WRITEABLE` naming the scope. The value is not written anywhere. What you
can do:

- **Ask first:** `findWriteTarget(key, scope)` returns where the write would go, or `null` if nowhere; nothing is
  created or changed.
- **Write to a scope that has a writable location:** typically `USER` for a person's own settings, or `RUNTIME` for
  values that only the running program needs (in memory).
- **Let mConfig create missing directories:** set `CREATE_MISSING_PATHS` to true; by default a directory that does not
  exist yet is not a write target.
- **In tests:** point the scope to a temporary directory with `setTestConfigPaths(scope, …)`; see
  [Test Mode](test-mode.md).

`put(key, value, scopes)` with a set of scopes writes to the highest-priority scope of the set and does not try the
others. To fall back from one scope to the next, check `findWriteTarget(key, scope)` for each, in your order, and write
to the first one that returns a target.


## Format caveats when writing

Some formats allow extraneous information to be added manually, which is
invisible from code.

e.g. Java Properties allow comments, but `java.util.Properties.load()` omits all of them.
So if you do a `load()` followed by a `store()`, the comments will be gone in the
stored version, and the keys come out in hash order.

mConfig's own format modules for Java Properties, INI and TOML, and the SnakeYAML module, keep comments and the
order of entries when they write; the Jackson-based modules do not. Which module does what, and how to choose:
[3.2 Comment Handling](comment-handling.md). mConfig also helps with layers and scopes: values a program changes
can go to a file of their own in a higher scope, leaving the file a person maintains untouched.

## Type Preservation (Planned)

**Current**: String-first impl (`String.valueOf(value)`) for simplicity.

**Planned**: Pass typed objects to formats (e.g., unquoted numbers/booleans in JSON/YAML). See `devdocs/type_preservation_plan.md`.

## Write Cache (Planned)

For batch writes, enable cache via future `ENABLE_CONFIG_CACHE` feature, then `flush()` to persist.

`flush()` will write cache and invalidate read cache.
