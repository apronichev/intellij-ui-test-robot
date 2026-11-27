# Development

How to build, change, and release this repository.

## Layout

```
intellij-ui-test-robot/
├── build.gradle.kts            shared config: Kotlin, toolchain 25, group, Maven repositories, version
├── settings.gradle.kts         the seven modules below
├── gradle.properties           ideVersion, rr_main_version, rr_build
├── remote-robot/               client core (also hosts server-side text extraction code)
├── remote-fixtures/            client fixtures; api/remote-fixtures.api is the public ABI dump
├── robot-server-core/          IdeRobot, XPath model, Rhino executor, SmoothRobot
├── robot-server-plugin/        Ktor server, plugin.xml, static/ (hierarchy page assets)
├── test-recorder/              Record UI Test window and locator generator
├── ide-launcher/               download and launch IDEs from tests
├── ui-test-example/            sample plugin and UI tests (Groovy build script)
├── migration-guide/            separate Gradle build, see below
├── docs/                       this documentation, plus images used by the top-level README
└── .github/                    workflows, Dependabot, CI helper scripts
```

## Toolchain

| Tool | Version | Set in |
|---|---|---|
| Gradle | 9.5.0 | `gradle/wrapper/gradle-wrapper.properties` |
| Kotlin Gradle plugin | 2.4.20 | root `build.gradle.kts` |
| IntelliJ Platform Gradle Plugin | 2.20.1 | root `build.gradle.kts` |
| Java toolchain | 25 | `kotlin { jvmToolchain(25) }` in root and `ui-test-example` |
| Target IDE | IntelliJ IDEA 2026.3 | `ideVersion` in `gradle.properties`, or `-PlocalIdePath=...` |

The build does not download JDKs. Gradle must find a JDK 25 on the machine.

Notable libraries: Retrofit 2.11 + Gson and OkHttp on the client, Ktor 3.6 (Netty, Gson) on the server, Rhino 1.7.15,
AssertJ Swing 3.17.1, Byte Buddy (for `MultipleParentClassLoader`), SLF4J API 2.0.

`robot-server-plugin` excludes `slf4j-api` from its runtime classpath, because the IDE provides it.

The library modules (`remote-robot`, `remote-fixtures`, `robot-server-core`, `test-recorder`) apply
`org.jetbrains.intellij.platform.base`, not the full `org.jetbrains.intellij.platform` plugin. The full plugin treats
a module as an IDE plugin: it renames the plain jar to `<name>-<version>-base.jar`, adds a `composed-jar` variant and
plugin.xml handling. Published POMs then get `<packaging>pom</packaging>` with no main jar, and plain project
dependencies on these modules (as in `ide-launcher` tests) are rejected. Only `robot-server-plugin` and
`ui-test-example` need the full plugin.

The library modules also declare `configurations.resolvable("intellijPlatformComposedJar")`. With the base plugin,
version 2.20.1's `intellijPlatformDoctor` task looks for that configuration, and `tasks --all` and IDE sync fail
without it (the build itself does not). Remove the line once the Gradle plugin is fixed.

## Building

```bash
./gradlew :remote-robot:build
./gradlew :remote-fixtures:build                  # includes checkKotlinAbi, see "Public API"
./gradlew :robot-server-core:build
./gradlew :test-recorder:build
./gradlew :robot-server-plugin:buildPlugin         # → robot-server-plugin/build/distributions/robot-server-plugin-<version>.zip
./gradlew :ide-launcher:build -x test              # its tests download and start a real IDE
./gradlew :ui-test-example:compileTestKotlin :ui-test-example:compileTestJava
```

The first build downloads IntelliJ IDEA `ideVersion` through the IntelliJ Platform Gradle Plugin. Use
`-PlocalIdePath=/path/to/IDE` to compile against an installed IDE instead.

Gradle patches the plugin's `since-build` to the target IDE's branch (263 for 2026.3), and `untilBuild` is unset. A
plugin zip built here installs only on that IDE version and newer.

## Trying changes

There are no unit tests in the library modules. Changes are verified against a running IDE.

**Server-side change** (`robot-server-core`, `robot-server-plugin`, `test-recorder`, or the server code in
`remote-robot`):

```bash
./gradlew :ui-test-example:runIdeForUiTests        # installs the plugin built from source
# in a second terminal
./gradlew :ui-test-example:test --tests org.intellij.examples.simple.plugin.RobotServerCompatibilityTest
```

`ui-test-example` uses `localPlugin(project(':robot-server-plugin'))`, so restarting `runIdeForUiTests` picks up
your change. For poking at the hierarchy page or the recorder by hand, `./gradlew :robot-server-plugin:runIde`
starts a sandbox IDE with the plugin on port 8080.

**Client-side change** (`remote-robot`, `remote-fixtures`): `ui-test-example` depends on both as project modules.
Write or adjust an example test that exercises the change and run it against `runIdeForUiTests`.

**ide-launcher:** `./gradlew :ide-launcher:test` downloads an IDE and the latest published robot-server plugin,
launches the IDE and runs `LauncherExampleTest`/`LauncherJavaExampleTest`. It takes minutes and needs a desktop.

## Compatibility rules

* **Client and server are released together but deployed separately.** Users mix versions. Do not remove or rename
  HTTP routes or JSON fields; add new ones.
* **Do not delete public API.** Mark it `@Deprecated` with a `ReplaceWith` and keep it working. The lambda API is the
  precedent: deprecated for years, still present.
* **Keep Java callers working.** Use `@JvmOverloads` on functions with default arguments and `@JvmStatic` on companion
  locator factories, as the existing fixtures do.
* **IDE APIs inside JavaScript strings are not compiled.** When you change a script, run it against the target IDE.
  The compiler will not catch a renamed platform method.

## Public API of remote-fixtures

`remote-fixtures` uses the Kotlin Gradle plugin's built-in ABI validation (`kotlin { abiValidation() }`, an
experimental API). `api/remote-fixtures.api` is the reference dump.

```bash
./gradlew :remote-fixtures:checkKotlinAbi    # part of `check` and `build`; fails if the public ABI changed
./gradlew :remote-fixtures:updateKotlinAbi   # rewrite the dump after an intended change
```

Commit the updated dump together with the API change, and review its diff: a removed or changed line is a breaking
change for users. The master publishing workflow runs `checkKotlinAbi` before publishing `remote-fixtures`.

Only `remote-fixtures` is checked. Changes to the public API of `remote-robot` need the same care without a tool to
catch them.

## Adding a fixture to remote-fixtures

1. Create `remote-fixtures/src/main/kotlin/com/intellij/remoterobot/fixtures/<Name>Fixture.kt`.
2. Constructor `(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent)`; extend `ComponentFixture`, or
   `ContainerFixture`/`CommonContainerFixture` if it has searchable children. Make it `open` if users may extend it.
3. Add `@FixtureName` and, when the widget has one obvious XPath, `@DefaultXpath`.
4. Put locator factories in a `companion object` with `@JvmStatic`: `byType()` built with `Locators.byType(...)`,
   plus `byText`, `byTooltipText`, and so on.
5. Read state with `callJs(..., runInEdt = true)` and act with `runJs`; wrap user-level operations in `step(...)`.
6. If it is a common widget, add finder methods to `CommonContainerFixture` (`thing(locator, timeout = 5s)`,
   `things(locator)`), with `@JvmOverloads`.
7. Run `./gradlew :remote-fixtures:updateKotlinAbi` and commit the changed `api/remote-fixtures.api`.
8. Exercise it from a test in `ui-test-example` and document it in [fixtures.md](fixtures.md).

## Adding a server endpoint

See [HTTP API → Adding an endpoint](http-api.md#adding-an-endpoint).

## Versions and releases

The version is `rr_main_version.rr_build` from `gradle.properties` (currently `0.11.24`), with `.$RUN_NUMBER` appended
when that environment variable is set. `robot-server-plugin` uses `0.0.1-SNAPSHOT` when `SNAPSHOT` is set.

Every library module (`remote-robot`, `remote-fixtures`, `robot-server-core`, `robot-server-plugin`, `test-recorder`,
`ide-launcher`) applies `maven-publish` with two repositories:

| Repository | URL | Credentials |
|---|---|---|
| `SpacePublic` | `https://packages.jetbrains.team/maven/p/ij/intellij-dependencies` | `SPACE_ACTOR`, `SPACE_TOKEN` |
| `SpaceInternal` | `https://packages.jetbrains.team/maven/p/iuia/qa-automation-maven` | `SPACE_INTERNAL_ACTOR`, `SPACE_INTERNAL_TOKEN` |

Publications: `remoteRobot`, `remoteFixtures`, `robotServerCoreJar`, `testRecorderJar`, `ideLauncher`,
`robotServerPlugin` (the plugin zip) and `robotServerJar` (the plugin's jar as `robot-server`). Each jar publication
also ships a sources jar. Task names follow Gradle's pattern, for example
`:remote-robot:publishRemoteRobotPublicationToSpacePublicRepository`.

Release flow:

1. Bump `rr_build` (or `rr_main_version`) in `gradle.properties`.
2. Pushing to a branch named `0.*` runs [`prepareDraftRelease.yml`](../.github/workflows/prepareDraftRelease.yml),
   which deletes old drafts and creates a draft GitHub release `v<version>`.
3. Publishing that release runs [`publishRelease.yml`](../.github/workflows/publishRelease.yml): builds and publishes
   everything to `SpacePublic` and attaches the plugin zip to the release.

Every push to `master` runs [`publishMaster.yml`](../.github/workflows/publishMaster.yml), which publishes to
`SpaceInternal` with the run number appended (and a snapshot plugin zip).

## CI workflows

| Workflow | Trigger | Does |
|---|---|---|
| `testBranch.yml` | push to any branch except `master` | Builds `remote-robot`, `remote-fixtures`, `ide-launcher` (no tests) and the plugin |
| `publishMaster.yml` | push to `master`, manual | Builds and publishes snapshots to the internal repository |
| `prepareDraftRelease.yml` | push to `0.*` | Creates a draft release |
| `publishRelease.yml` | release published | Publishes to the public repository |
| `runTest.yml` | manual | Runs `ui-test-example` on Linux (Xvfb), macOS, Windows with video, uploads reports on failure |
| `runLauncherTest.yml` | manual | Runs `ide-launcher` tests on Windows |
| `runMigrationGuide.yml` | push to `migration-guide/**` on `master`, nightly, manual | Runs the Starter/Driver side of the migration guide under Xvfb with screen recording and a Slack alert on failure |

Dependabot updates GitHub Actions and the Gradle builds daily.

## The migration guide

[`migration-guide/`](../migration-guide) is a separate Gradle build with its own wrapper, settings (with the Foojay
toolchain resolver) and modules. It is not part of the root build. It uses the **published** `remote-robot` and
`remote-fixtures` `0.11.23` and IntelliJ IDEA 2026.1, so changes to the modules here do not affect it until a new
version is published and the guide is updated. Run its commands from inside `migration-guide/`; see its
[README](../migration-guide/README.md).

## Known inconsistencies

Things that are out of date in the repository today. Fix them when you touch the area.

* The workflows set up Java 17, while the build requests a Java 25 toolchain that nothing installs.
* `runTest.yml` collects logs from `build/idea-sandbox/system/log`, the 1.x Gradle plugin layout.
* The top-level README states `0.11.23` as the latest version and links to
  `ide-launcher/src/test/kotlin/.../CommandLineProjectTest.kt`, which does not exist (the Kotlin example is
  `LauncherExampleTest.kt`).
* `IdeDownloader` falls back to robot-server plugin `0.11.15` when it cannot read the Maven metadata.
* `Ide.IDEA_COMMUNITY` points at a product that has no new releases from 2025.3.
* The test recorder's generated code imports `java.util.Duration` instead of `java.time.Duration`.
* JUnit artifacts are mixed: `junit-jupiter-api` 5.10.0 with `junit-jupiter-engine` 5.9.x.
* `EditorFixture.text` and `JTextFieldFixture.text` setters do not escape every character that is special in a JS
  string literal.

## Style

* Kotlin official code style (`kotlin.code.style=official`).
* Older files carry a JetBrains Apache 2.0 copyright header; keep it when editing them.
* Annotate script parameters with `@Language("JS")` and XPath parameters with `@Language("XPath")` for IDE support.
* Wrap user-visible operations in `step("...")` so test logs stay readable.
