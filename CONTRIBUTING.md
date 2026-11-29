# Contributing

1. Use JDK 25 and the Maven Wrapper. Do not require a globally installed Maven.
2. Keep source compatible with Java 17; do not use APIs newer than Java 17 in common code.
3. Follow the AP CSA syntax policy: no lambdas, method references, `var`, streams, switch expressions, records, sealed classes, pattern matching, text blocks, or custom generic class declarations.
4. Use explicit types, traditional loops, and named callback classes.
5. Run `./mvnw test` before committing. `ApCsaSyntaxTest` must pass.
6. Use Conventional Commits.
7. Use American English in source, docs, UI text, and commits.
8. Never commit credentials, local data, or generated build output.
