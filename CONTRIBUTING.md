# Contributing to Java Concur

Thank you for your interest in contributing to `Java Concur`! We welcome bug reports, feature suggestions, and pull requests.

## Development Setup

### Requirements
- **JDK**: Java 21 or newer (Java 25 recommended for local builds)
- **Gradle**: Configured wrapper included

### Build and Run Tests
To compile the codebase and run all unit and integration tests:
```bash
./gradlew clean check
```

### Run Concurrency Stress Tests
We have stress tests to verify race conditions under high concurrency. To execute them:
```bash
./gradlew stressTest -PstressIterations=5000
```

### Run Benchmarks
To compile and run the JMH performance benchmarks:
```bash
./gradlew benchmarks:benchmark
```

## Pull Request Guidelines

1. **Keep it Dependency-Light**: Do not add third-party dependencies to the core module.
2. **Follow Concurrency Principles**: Ensure all operations are thread-safe and avoid holding locks over blocking calls (e.g. while waiting for operations to complete).
3. **No Preview Features**: Keep the production source free from Java preview features.
4. **Write Tests**: Every fix or feature must include unit tests and/or stress tests where applicable.

## Java Concur 0.3.0 verification

Use Java 25 for development and retain Java 21 bytecode compatibility. Verify both
supported toolchains before proposing a release:

```bash
./gradlew clean build -PjavaToolchainVersion=21
./gradlew clean build -PjavaToolchainVersion=25
./gradlew test e2eTest stressTest jacocoAggregateReport -PstressIterations=10000
./gradlew benchmarks:benchmark
./gradlew publishToMavenLocal
./gradlew --no-configuration-cache -PcentralRelease validatePom
```

Coverage reports are in `build/reports/jacoco/aggregate/`. Benchmark interpretation
and commands are documented in [benchmarks/README.md](benchmarks/README.md).
Package/type and configuration migrations are documented in [MIGRATION.md](MIGRATION.md).
The default publishing group is `com.lemadane.concur`; Maven Central uses
`io.github.lemadane` only when `-PcentralRelease` is supplied. Remote publication,
repository renaming, pushing, and release tagging are separate release actions.
