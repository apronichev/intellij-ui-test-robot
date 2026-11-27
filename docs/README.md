# IntelliJ UI Test Robot: documentation

> **Deprecated.** New UI tests for IntelliJ-based IDEs should use
> [Starter and Driver](https://plugins.jetbrains.com/docs/intellij/integration-tests.html).
> The [migration guide](../migration-guide/README.md) implements the same five scenarios with both frameworks.
> These docs cover maintaining existing Remote Robot suites and this repository.

Remote Robot drives a running IntelliJ-based IDE from a test process over HTTP, the way Selenium WebDriver drives
a browser. The IDE runs a plugin called **robot-server**. The test uses a client library called **remote-robot**,
plus a set of ready-made widget wrappers called **remote-fixtures**.

```
┌──────────────────────────┐   HTTP + JSON (port 8580 by default)   ┌────────────────────────────────────┐
│ Test JVM (JUnit, ...)    │ ─────────────────────────────────────▶ │ IDE JVM                            │
│                          │                                        │                                    │
│  remote-robot            │  find components by XPath              │  robot-server-plugin (Ktor/Netty)  │
│  remote-fixtures         │  run / call JavaScript                 │  robot-server-core (IdeRobot)      │
│  your page objects       │  extract text, take screenshots        │  test-recorder                     │
└──────────────────────────┘ ◀───────────────────────────────────── └────────────────────────────────────┘
```

## Contents

| Document | Read it when you want to |
|---|---|
| [Getting started](getting-started.md) | Run the example suite, add the robot to a plugin project, or launch an IDE from a test |
| [Writing tests](writing-tests.md) | Find components, build page objects, wait for UI state, type, click, read text, take screenshots, log steps |
| [JavaScript execution](javascript.md) | Read or change IDE state with `runJs` and `callJs`: script context, threading, return types, class loading |
| [Fixtures reference](fixtures.md) | Look up what each class in `remote-fixtures` does |
| [Configuration](configuration.md) | Look up a system property, Gradle property or launch flag |
| [Architecture](architecture.md) | Understand how a request travels from a test to a Swing component and back |
| [HTTP API](http-api.md) | Call the robot-server without the client library, or add an endpoint |
| [Troubleshooting](troubleshooting.md) | Fix clicks that do nothing, CI without a display, licensing prompts, flaky lookups |
| [Development](development.md) | Build, change, version, and publish this repository |

## Modules at a glance

| Module | Kind | Published as | Purpose |
|---|---|---|---|
| [`remote-robot`](../remote-robot) | Client library | `com.intellij.remoterobot:remote-robot` | `RemoteRobot`, locators, `Fixture` base classes, JS calls, waits, step logging |
| [`remote-fixtures`](../remote-fixtures) | Client library | `com.intellij.remoterobot:remote-fixtures` | Fixtures for Swing widgets and a few IDE parts, keyboard helpers, `CommonSteps` |
| [`robot-server-core`](../robot-server-core) | Server library | `com.intellij.remoterobot:robot-server-core` | `IdeRobot`, XPath model of the Swing tree, Rhino JS executor, smooth AWT robot |
| [`robot-server-plugin`](../robot-server-plugin) | IDE plugin | `robot-server-plugin` (zip), `robot-server` (jar) | HTTP server, UI hierarchy web page, starts on IDE frame creation |
| [`test-recorder`](../test-recorder) | Server library | `com.intellij.remoterobot:test-recorder` | **Record UI Test** window that generates Kotlin test code from clicks |
| [`ide-launcher`](../ide-launcher) | Client library | `com.intellij.remoterobot:ide-launcher` | Downloads an IDE and the robot-server plugin, launches the IDE from a test |
| [`ui-test-example`](../ui-test-example) | Example | not published | Sample plugin and UI tests in Kotlin and Java |
| [`migration-guide`](../migration-guide) | Separate Gradle build | not published | Same scenarios written with Remote Robot and with Starter/Driver |

Artifacts are published to `https://packages.jetbrains.team/maven/p/ij/intellij-dependencies`.

## Other sources

* [Top-level README](../README.md): the original user guide.
* [ui-test-example FAQ](../ui-test-example/README.md): platform-specific answers (macOS permissions, licenses, EAP login).
* [Slack channel](https://jetbrains-platform.slack.com/archives/C026SVA9MMM) for questions.
