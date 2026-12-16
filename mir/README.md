# Mir

Mir is an independent Gradle build. Its JVM test support module uses the Maven coordinates `bes.max.mir:mir-test-support:0.1.0-SNAPSHOT`. Mir owns its settings, convention build and version catalog.

## Standalone host check

Use Gradle 9.3.1 on `PATH` and set `JAVA_HOME` to a JDK 21 installation. Run the standalone smoke check from the Mir directory.

```sh
gradle -I verification/bootstrap.init.gradle.kts :mirStandaloneSmoke --no-configuration-cache
```

The check verifies the module's coordinates, its JVM convention and its test dependency graph. To verify isolation, copy the Mir directory outside Bmaps, excluding Gradle caches and build outputs, and run the same command from that copy. The build requires only Gradle and the JDK.

## Bmaps composite check

Run the composite smoke check from the Bmaps root.

```sh
./gradlew -I mir/verification/bootstrap.init.gradle.kts :mirCompositeSmoke --configure-on-demand --no-configuration-cache
```

The check requests the Maven coordinates in an isolated configuration and verifies that Gradle selected `:mir-test-support` from the `:mir` included build. Bmaps product modules have no Mir dependency. The check resolves the JVM dependency graph without assembling the application.
