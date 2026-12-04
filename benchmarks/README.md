# Java Concur benchmarks

The JMH suite compares direct virtual-thread creation/joining with the `Concur`
static facade, `ConcurRuntime`, and `ConcurScope`. All four cases perform a trivial
operation to measure task-management overhead, not application throughput or I/O
scalability.

```bash
./gradlew benchmarks:benchmark
```

`ConcurBenchmark` uses one fork, two one-second warmup iterations, and three
one-second measurement iterations. Throughput is reported in operations per second.
The benchmark launcher follows `-PjavaToolchainVersion` (21 by default).

To retain machine-readable results:

```bash
./gradlew benchmarks:benchmark -PjavaToolchainVersion=25 --args='-rf json -rff build/jmh-results.json'
```

The JSON file is written to `benchmarks/build/jmh-results.json`.

Run on an otherwise idle machine and compare the same JDK, hardware, and JMH
settings. The short default run is a smoke benchmark; noisy measurements and broad
confidence intervals should not be used to make performance claims. Virtual threads
do not automatically accelerate CPU-bound work.
