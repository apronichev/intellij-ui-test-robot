# CLAUDE.md

Guidance for working in this repository. Full documentation is in [`docs/`](docs/README.md); read the relevant page
before changing an area.

## What this is

Remote Robot: a Selenium-like framework for UI tests of IntelliJ-based IDEs. A plugin (`robot-server-plugin`) runs an
HTTP server inside the IDE; tests use a client library (`remote-robot`, `remote-fixtures`) to find Swing components by
XPath, run JavaScript (Rhino) inside the IDE, read painted text, click and type.

**The library is deprecated** in favour of Starter/Driver. Work here is maintenance: keep it building against new IDE
versions, fix bugs, keep existing users working. Do not add large features. `migration-guide/` shows the replacement.

## Modules

| Module | Role |
|---|---|
| `remote-robot` | Client core: `RemoteRobot`, `Locator`/`byXpath`, `Fixture`/`ComponentFixture`/`ContainerFixture`, `runJs`/`callJs`, `waitFor`, `step`. Also contains server-side text extraction (`fixtures/dataExtractor/server`, `fixtures/server`) and data classes shared with the server |
| `remote-fixtures` | Ready-made fixtures (`JButtonFixture`, `JTreeFixture`, `TextEditorFixture`, ...), `CommonContainerFixture`, `Keyboard`, `Locators`, `CommonSteps`. Public ABI tracked in `api/remote-fixtures.api` |
| `robot-server-core` | Server logic: `IdeRobot` (component cache, find, JS, screenshots), `XpathDataModelCreator` (Swing tree → DOM), `RhinoJavaScriptExecutor`, `SmoothRobot` |
| `robot-server-plugin` | The IDE plugin: `RobotServerStarter` (`AppLifecycleListener`), `RobotServerImpl` (Ktor routes), hierarchy page assets in `src/main/resources/static` |
| `test-recorder` | "Record UI Test" window; generates Kotlin from clicks |
| `ide-launcher` | Downloads an IDE + robot plugin and launches it from a test |
| `ui-test-example` | Sample plugin and UI tests (Groovy build script); the integration test bed for every change |
| `migration-guide` | **Separate Gradle build** (own wrapper and settings), uses published 0.11.23 artifacts and IDEA 2026.1. Not affected by changes in the root build |

Dependency direction: `remote-robot` ← `remote-fixtures` ← `test-recorder`; `remote-robot` ← `robot-server-core` ←
`robot-server-plugin` (which also depends on `test-recorder`).

## Build

Requires a JDK 25 installed locally (toolchain 25; the root build does not download JDKs). Gradle wrapper 9.5.0. The
first build downloads IntelliJ IDEA `ideVersion` (2026.3, `gradle.properties`); `-PlocalIdePath=/path/to/IDE` uses an
installed one.

```bash
./gradlew :remote-robot:build
./gradlew :remote-fixtures:build                 # includes :remote-fixtures:checkKotlinAbi
./gradlew :robot-server-core:build :test-recorder:build
./gradlew :robot-server-plugin:buildPlugin       # zip in robot-server-plugin/build/distributions/
./gradlew :ide-launcher:build -x test            # its tests download and launch a real IDE
./gradlew :ui-test-example:compileTestKotlin :ui-test-example:compileTestJava
```

There are no unit tests. Compiling everything above is the minimum check for any change.

## Running UI tests

UI tests need a running IDE and a desktop session; they move the real mouse. Two terminals:

```bash
./gradlew :ui-test-example:runIdeForUiTests      # blocks; IDE with robot-server (from source) on port 8082
./gradlew :ui-test-example:test --tests org.intellij.examples.simple.plugin.RobotServerCompatibilityTest
```

`RobotServerCompatibilityTest` uses no mouse input and is the quickest end-to-end check of server + client. Other
example tests drive the UI and fail if anything else uses the mouse or keyboard. Do not start `runIdeForUiTests` or
UI tests unless the user asked for it or confirmed the machine can be used for it. If you cannot run them, say so
in your report; do not claim a server or fixture change works based on compilation alone.

## Rules

* **Compatibility.** Published clients and servers of different versions talk to each other. Never remove or rename
  HTTP routes, JSON field names, or public API. Deprecate with `@Deprecated(..., ReplaceWith(...))` and keep it working.
* **Gradle plugins.** Library modules (`remote-robot`, `remote-fixtures`, `robot-server-core`, `test-recorder`) apply
  `org.jetbrains.intellij.platform.base`. Do not switch them to the full `org.jetbrains.intellij.platform` plugin: it
  publishes a `-base.jar` with POM packaging `pom` and breaks project dependencies. Keep their
  `configurations.resolvable("intellijPlatformComposedJar")` line (Gradle plugin 2.20.1 workaround for `tasks --all`
  and IDE sync).
* **Java callers.** Public Kotlin API must stay usable from Java: `@JvmOverloads` on functions with defaults,
  `@JvmStatic` on companion locator factories, `Class<T>` overloads next to reified ones.
* **ABI dump.** After changing public API in `remote-fixtures`, run `./gradlew :remote-fixtures:updateKotlinAbi` and
  commit `api/remote-fixtures.api` in the same change.
* **JavaScript in strings is not compiled.** Many fixtures are a line of JS calling IntelliJ Platform APIs. When you
  touch one, check the platform API exists in the target IDE version, and JSON-encode any value spliced into a script
  (quotes, backslashes, newlines break naive templates). `callJs` results must be non-null and `Serializable`.
* **Threading.** Read Swing state with `runInEdt = true`. Never block the EDT inside a script waiting for something
  that needs the EDT; post with `invokeLater` and wait on the client.
* **Security.** The server executes arbitrary code with no authentication. Keep the default `127.0.0.1` binding in
  examples and docs; never suggest `robot-server.host.public=true` without the warning.
* **New endpoint:** implement in `IdeRobot` (return `Result` via `getResult`), route in `RobotServerImpl`, response
  class on both sides with matching JSON names, method in `IdeRobotApi` + `IdeRobotClient`, public API on
  `RemoteRobot`/`Fixture`. See `docs/http-api.md`.
* **New fixture:** see `docs/development.md#adding-a-fixture-to-remote-fixtures`.
* **Versions** come from `rr_main_version.rr_build` in `gradle.properties`. Bump `rr_build` only when the user asks for
  a release.
* **Secrets.** Never commit license keys (`*.key`), `SPACE_*` tokens, or sandbox directories. Keep key files outside
  the checkout.
* **Style.** Kotlin official code style. Keep existing copyright headers. Wrap user-visible fixture operations in
  `step("...")`.

## Docs

`docs/` is the maintained documentation; the top-level `README.md` is the original user guide. When you change
behaviour, defaults, commands, or public API, update the matching page in `docs/` in the same change:

| Change | Page |
|---|---|
| Build, toolchain, CI, publishing | `docs/development.md` |
| System properties, launch flags, defaults | `docs/configuration.md` |
| Routes or JSON | `docs/http-api.md` |
| Fixtures | `docs/fixtures.md` |
| JS context, threading, return values | `docs/javascript.md` |
| Finding, waiting, page objects, recorder | `docs/writing-tests.md` |
| Server internals | `docs/architecture.md` |
| New failure mode and its fix | `docs/troubleshooting.md` |

`docs/development.md#known-inconsistencies` lists known stale spots in the repo; remove an entry when you fix it.
