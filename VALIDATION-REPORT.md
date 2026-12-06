# LogicGuard 2.1.0 — Validation report

## Checks completed in this environment

- Runtime: OpenJDK 21.0.12.1.
- Compiled the pure-Java movement, packet-invariant, packet-config, and teleport-ack classes with `javac -Xlint:all -Werror`.
- Compiled and executed 29 test methods from the matching test classes using a temporary lightweight JUnit-compatible test harness: **29 passed, 0 failed**.
- Parsed all 16 Java source files with the JDK compiler parser: **syntax pass**. This parses source but does not type-check Bukkit/Paper/PacketEvents integration classes.
- Parsed `pom.xml`, `plugin.yml`, and `config.yml`: **pass**.

## Checks not completed

- `mvn clean verify` was not run. Maven is not installed in the authoring environment, and dependency downloads could not resolve external hosts. Therefore no compiled plugin JAR is included.
- No live Paper 1.21.11 + PacketEvents server was available. Plugin loading, runtime packet callbacks, real player movement, setbacks, and compatibility with other plugins still require an integration run.

## Release status

This archive is a tested **beta source release**, not a certified bug-free production anticheat. In particular, movement validation is still a conservative kinematic envelope plus endpoint collision guard, not a complete tick-by-tick recreation of Minecraft 1.21.11 movement physics. Do not enable automatic setbacks on a public production server until you have run `mvn clean verify` and exercised it on a disposable test server with your actual plugins and latency conditions.
