# Quality Policy

This document is the source of truth for the Java language subset and the
structural rules this repository enforces. The checks that implement it are
`src/test/java/com/tetherolide/quality/ApCsaSyntaxTest.java` and
`src/test/java/com/tetherolide/quality/QualityMetricsTest.java`. Run them with:

```powershell
pwsh -File scripts/development/check-syntax.ps1
```

The checks scan every `.java` file under `src` and `scripts`, including tests
and examples. Nothing is exempt because of its location.

## AP CSA language subset

The code must stay readable for a student who knows AP Computer Science A.

### Permitted

- Classes, interfaces, enums, abstract classes, and nested types.
- `public`, `private`, `protected`, `static`, `final`, `abstract`, `synchronized`.
- Primitive types, arrays, and generic type *use* such as `ArrayList<String>`.
- `if`, `else`, `for`, enhanced `for`, `while`, `do`, `switch` statements.
- `try`, `catch`, `finally`, `throw`, `throws`.
- Explicit type arguments: `new ArrayList<String>()`.
- Anonymous and named inner classes.
- Constructors, overloaded methods, `@Override`.
- `StringBuilder`, `HashMap`, `HashSet`, `ArrayList`, and the rest of the
  standard library.

### Prohibited

| Construct | Example that fails |
|---|---|
| Lambdas | `items.forEach(item -> ...)` |
| Method references | `String::valueOf` |
| `var` | `var count = 0;` |
| Streams | `list.stream().filter(...)` |
| `record` declarations | `record Point(int x, int y) {}` |
| Sealed / non-sealed types | `sealed interface Shape` |
| Pattern matching for `instanceof` | `if (value instanceof String text)` |
| Switch expressions | `return switch (kind) { ... };` |
| Text blocks | `"""..."""` |
| Custom generic class declarations | `class Box<T> {}` |

Generic *use* (`List<String>`, `Map<UUID, Long>`) is allowed; declaring your own
type parameter is not.

These rules are enforced by `ApCsaSyntaxTest.allJavaSourcesUseApprovedSyntax`,
which reports `file:line` for every match after removing comments and string
contents.

## Structural and readability rules

| Rule | Limit | Enforced by |
|---|---|---|
| Method length | at most 60 lines, signature to closing brace | `QualityMetricsTest.methodsStayWithinLengthLimit` |
| Nesting depth | at most 5 blocks inside a method body | `QualityMetricsTest.methodsStayWithinNestingLimit` |
| Principal type | exactly one top-level type per file | `QualityMetricsTest.filesDeclareOnePrincipalType` |
| Wildcard imports | none in `src/main/java` | `QualityMetricsTest.mainSourcesUseNoWildcardImports` |
| Standard streams | no `System.out` / `System.err` in `src/main/java` | `QualityMetricsTest.mainSourcesWriteNoStandardStreams` |
| Empty catch | a catch body must contain a statement or an explanatory comment | `QualityMetricsTest.sourcesHaveNoEmptyCatchBlocks` |
| Work markers | no `TODO` / `FIXME` | `QualityMetricsTest.sourcesHaveNoMarkerComments` |
| Magic endpoints | no hardcoded host/port literals in `src/main/java` | `QualityMetricsTest.mainSourcesHaveNoMagicEndpoints` |
| Cyclomatic complexity | at most 15 decision points per method | `QualityMetricsTest.methodsStayWithinComplexityLimit` |
| Parameters | at most 6 per method or constructor | `QualityMetricsTest.methodsStayWithinParameterLimit` |
| Boolean parameters | at most 1 per method | `QualityMetricsTest.methodsTakeAtMostOneBooleanParameter` |
| Class length | at most 900 lines per top-level type | `QualityMetricsTest.classesStayWithinLengthLimit` |
| File length | at most 1200 lines per file | `QualityMetricsTest.filesStayWithinLengthLimit` |
| Public fields | a `public` field must be `static final` | `QualityMetricsTest.sourcesExposeNoMutablePublicFields` |
| Null returns | every `return null` needs a nearby why-comment | `QualityMetricsTest.sourcesExplainEveryNullReturn` |

Details:

- **Method length and nesting** are measured on comment- and string-stripped
  source, so a long comment does not count and a brace inside a string does not
  distort the count. Constructors count as methods. A method's line count is
  from its signature line to the line holding its closing brace.
- **Principal type** counts top-level declarations only; nested helper types
  inside the principal type are fine.
- **Standard streams**: production code reports through the logging and UI
  layers. A class that genuinely must print can be listed in
  `SYSTEM_STREAM_ALLOWED`; the list is empty today.
- **Empty catch**: a comment that explains why the error is ignored counts as
  handling it, because each existing site documents a deliberate best-effort
  close or cleanup. A bare `catch (Exception error) { }` fails.
- **Magic endpoints**: host/port literals such as `http://localhost:11434`
  belong in `src/main/resources/provider-profiles/profiles.json` or another
  provider profile resource. Provider UI configuration that must name a local
  runtime is listed in `MAGIC_LITERAL_ALLOWED`; today that is only
  `ui/providers/ProvidersView.java`. Scheme prefixes used for validation
  (`startsWith("http://")`) are not endpoints and are not flagged.

## Style metrics

These rules exist because readability and testability fail long before the
compiler complains.

- **Cyclomatic complexity** counts one decision per `if`, `for`, `while`, `do`,
  `case`, `catch`, and per `&&`, `||`, and `?:`. A method above 15 is doing too
  many things to review or test in one place; extract a named helper.
- **Parameters** above six means callers pass a positional soup and every new
  input breaks every call site. Group related inputs into a small named
  parameter object.
- **Boolean parameters** above one means a call such as `render(true, false)` is
  unreadable at the call site and usually hides two different methods. Split it
  or pass a named enum.
- **Class and file length** cap how much a reader must hold in mind. Split a
  class only where a cohesive subset exists (a helper type, a rendering
  concern, a repository concern); do not split for the sake of the number.
- **Public fields** are mutable global state and cannot enforce invariants. Use
  `private` fields with accessors, or `static final` constants.
- **Null returns** are silent failure modes. When a method can return `null`,
  a nearby comment must say why and what the caller should do.

## Exemptions

`QualityMetricsTest` carries two explicit arrays,
`METHOD_LENGTH_EXEMPTIONS` and `NESTING_EXEMPTIONS`, recording violations that
existed when each metric was introduced. They exist because the rule must not
break the build on legacy code, and they are keyed by `path#methodName`.

- Adding an exemption requires the same review as any other code change.
- An exemption that no longer matches a violation fails the test as
  `stale exemption`, so the list cannot quietly grow.
- Exemptions are keyed by method name, so an overloaded method with an
  exempted name is exempt too. Prefer splitting a method over relying on that.

New code must pass the rules without an exemption.

The seven style metrics use a count ratchet instead of an exemption array:
`COMPLEXITY_BASELINE`, `PARAMETER_BASELINE`, `BOOLEAN_PARAMETER_BASELINE`,
`CLASS_LENGTH_BASELINE`, `FILE_LENGTH_BASELINE`, `PUBLIC_FIELD_BASELINE`, and
`NULL_RETURN_BASELINE` record the violation count measured when the rules were
introduced. A test fails when the count grows, so new code cannot add debt, and
a count may only be lowered as violations are fixed. This is an incremental
adoption: the backlog is large (the biggest classes are UI views and the main
shell), so the ratchet keeps the build green while the work proceeds. The
current counts are:

| Metric | Baseline |
|---|---|
| Complexity | 0 |
| Parameters | 0 |
| Boolean parameters | 0 |
| Class length | 0 |
| File length | 0 |
| Public fields | 0 |
| Null returns | 0 |

Every baseline is zero, so a new violation fails immediately. JNA `Structure`
subclasses are exempt from the public-field rule inside the scanner because their
public instance fields are the native memory layout by contract.

## Verification

`scripts/development/check-syntax.ps1` runs both test classes through Maven and
fails on the first violation set. Performance regressions are checked
separately by `scripts/development/compare-benchmarks.ps1` against
`scripts/development/performance-baseline.json`.
