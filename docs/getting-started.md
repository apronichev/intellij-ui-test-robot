# Getting started

1. [Prerequisites](#prerequisites)
2. [Run the example suite in this repository](#run-the-example-suite-in-this-repository)
3. [Add Remote Robot to your plugin project](#add-remote-robot-to-your-plugin-project)
4. [Launch the IDE from the test with ide-launcher](#launch-the-ide-from-the-test-with-ide-launcher)
5. [Connect to an IDE on another machine](#connect-to-an-ide-on-another-machine)
6. [Your first test](#your-first-test)

## Prerequisites

* **JDK.** This repository builds with a Java 25 toolchain (`jvmToolchain(25)`). Gradle finds an installed JDK 25;
  the root build does not configure automatic toolchain download. The Gradle wrapper is 9.5.0.
* **A desktop session.** Tests move the real mouse and type with real key events. On Linux CI use Xvfb (see
  [Troubleshooting](troubleshooting.md#running-on-ci-without-a-display)). Leave the machine alone while tests run:
  whatever window is in front receives the input.
* **macOS:** grant Accessibility permission to the app that starts the IDE (your terminal or IntelliJ IDEA) under
  **System Settings → Privacy & Security → Accessibility**. Without it the pointer never moves and tests fail on
  timeouts that look unrelated.
* **Network access** on the first run. Gradle downloads the IDE and the dependencies.

## Run the example suite in this repository

[`ui-test-example`](../ui-test-example) is a tiny plugin (a **Say Hello** action) plus UI tests for it and for
basic IDE workflows. It targets IntelliJ IDEA 2026.3 (`ideVersion` in [`gradle.properties`](../gradle.properties)).
Since 2025.3 there is one IntelliJ IDEA distribution; Ultimate features need a subscription, and without one
the sandbox runs in free mode.

**Terminal 1**: start the IDE with the robot-server plugin on port 8082. The task blocks until you close the IDE.

```bash
./gradlew :ui-test-example:clean :ui-test-example:runIdeForUiTests
```

Wait until the Welcome screen is visible.

**Terminal 2**: run the tests against the live IDE.

```bash
./gradlew :ui-test-example:test
```

Useful variations:

```bash
# Smoke test: checks the build is 2026.3 and the server answers, no mouse input
./gradlew :ui-test-example:test --tests org.intellij.examples.simple.plugin.RobotServerCompatibilityTest

# The "Debug your first Java application" tutorial; JAVA_HOME must point to a JDK 25
./gradlew :ui-test-example:test --tests org.intellij.examples.simple.plugin.DebugFirstJavaAppTest

# Use an installed IDE instead of downloading one (pass it to both commands)
./gradlew -PlocalIdePath="/Applications/IntelliJ IDEA.app" :ui-test-example:runIdeForUiTests

# Activate Ultimate features with an offline key (keep the key outside the checkout)
./gradlew -Porg.jetbrains.intellij.platform.subscriptionKey=/absolute/path/to/idea.key :ui-test-example:runIdeForUiTests
```

The `test` task is never up to date (`outputs.upToDateWhen { false }`), because its result depends on the running
IDE, not on the sources.

What is in the example:

| Test | Shows |
|---|---|
| `RobotServerCompatibilityTest` | Minimal `callJs` and `findAll` against a running IDE |
| `CreateCommandLineKotlinTest`, `CreateCommandLineJavaTest` | Page objects, `CommonSteps`, `Keyboard`, editor and gutter fixtures, the same flow in Kotlin and Java |
| `DebugFirstJavaAppTest` | A long real-world scenario: project wizard, editor, run configurations, debugger state read through IDE APIs, synthetic Swing events instead of OS input |
| `GlobalAndLocalMapExamplesTest` | Keeping state between JS calls with `global` and `local` |
| `SayHelloKotlinTest`, `SayHelloJavaTest` | Testing your own plugin's action and dialog (disabled by default) |

Supporting code: `pages/` holds page objects (`WelcomeFrame`, `IdeaFrame`, `DialogFixture`, `ActionMenuFixture`),
`utils/RemoteRobotExtension.kt` is a JUnit 5 extension that injects `RemoteRobot` and saves the UI hierarchy and
frame images on failure, and `utils/StepsLogger.kt` turns on step logging.

## Add Remote Robot to your plugin project

The setup below uses the [IntelliJ Platform Gradle Plugin 2.x](https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html).
It is the configuration the [migration guide](../migration-guide/remote-robot/build.gradle.kts) runs nightly.

```kotlin
// build.gradle.kts
import org.gradle.process.CommandLineArgumentProvider

val remoteRobotVersion = "0.11.23" // see "Versions" below

repositories {
    mavenCentral()
    maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies")
    intellijPlatform { defaultRepositories() }
}

dependencies {
    testImplementation("com.intellij.remoterobot:remote-robot:$remoteRobotVersion")
    testImplementation("com.intellij.remoterobot:remote-fixtures:$remoteRobotVersion")
    testImplementation("org.junit.jupiter:junit-jupiter-api:5.10.0")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
    // Optional: log HTTP traffic between the test and the IDE
    testImplementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    intellijPlatform {
        intellijIdea("2026.3")
    }
}

intellijPlatformTesting.runIde.register("runIdeForUiTests") {
    task {
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf(
                "-Drobot-server.port=8082",
                "-Dide.mac.message.dialogs.as.sheets=false",
                "-Djb.privacy.policy.text=<!--999.999-->",
                "-Djb.consents.confirmation.enabled=false",
                "-Dide.mac.file.chooser.native=false",
                "-DjbScreenMenuBar.enabled=false",
                "-Dapple.laf.useScreenMenuBar=false",
                "-Didea.trust.all.projects=true",
                "-Dide.show.tips.on.startup.default.value=false",
            )
        })
    }
    plugins {
        robotServerPlugin(remoteRobotVersion)
    }
}

tasks.test {
    useJUnitPlatform()
    outputs.upToDateWhen { false }
}
```

Every flag is explained in [Configuration](configuration.md#ide-launch-flags). The plugin under development is
installed into the sandbox automatically because `runIdeForUiTests` belongs to the same project.

Inside this repository [`ui-test-example/build.gradle`](../ui-test-example/build.gradle) does the same, except that it
installs the robot-server plugin built from source with
`localPlugin(project.dependencies.project(path: ':robot-server-plugin'))` and depends on the client modules as
projects.

### Versions

The client libraries and the server plugin come from the same build and share one version. Keep them equal.
This checkout builds `0.11.24` (`rr_main_version` + `rr_build` in [`gradle.properties`](../gradle.properties));
the newest version the README and the migration guide use is `0.11.23`. To see what is published, open
`https://packages.jetbrains.team/maven/p/ij/intellij-dependencies/com/intellij/remoterobot/robot-server-plugin/maven-metadata.xml`.

### Older Gradle plugin (1.x)

Projects still on `org.jetbrains.intellij` 1.x configure the same thing through the `runIdeForUiTests` and
`downloadRobotServerPlugin` tasks:

```groovy
runIdeForUiTests {
    systemProperty "robot-server.port", "8082"
}
downloadRobotServerPlugin {
    version = REMOTE_ROBOT_VERSION
}
```

## Launch the IDE from the test with ide-launcher

[`ide-launcher`](../ide-launcher) starts an IDE from inside a test instead of from a Gradle task. It is useful when
the tests need a fresh IDE per class, a specific build, or no Gradle plugin at all.

```kotlin
testImplementation("com.intellij.remoterobot:ide-launcher:$remoteRobotVersion")
```

```kotlin
val client = OkHttpClient()
val tmpDir: Path = Files.createTempDirectory("launcher")
val downloader = IdeDownloader(client)

val ideProcess: Process = IdeLauncher.launchIde(
    pathToIde = downloader.downloadAndExtract(Ide.IDEA_ULTIMATE, tmpDir, Ide.BuildType.RELEASE),
    additionalProperties = mapOf("robot-server.port" to 8082, "idea.trust.all.projects" to true),
    additionalVmOptions = emptyList(),
    requiredPluginsArchives = listOf(downloader.downloadRobotPlugin(tmpDir), pathToMyPluginZip),
    ideSandboxDir = tmpDir,
)

val remoteRobot = RemoteRobot("http://127.0.0.1:8082", client)
waitFor(Duration.ofSeconds(120), Duration.ofSeconds(5)) {
    runCatching { remoteRobot.callJs<Boolean>("true") }.getOrDefault(false)
}
// ... tests ...
ideProcess.destroy()
```

What it does:

* `IdeDownloader.downloadAndExtract(ide, toDir, buildType = EAP, version = null, buildNumber = null)` asks
  `data.services.jetbrains.com/products/releases` for the first build with a download for the host OS that matches
  the filters, downloads it, and unpacks it (`tar` on Linux, `hdiutil` on macOS, zip on Windows).
  `downloadAndExtractLatestEap(ide, toDir)` is a shortcut.
* `IdeDownloader.downloadRobotPlugin(toDir, version = null)` downloads `robot-server-plugin-<version>.zip`. Without a
  version it reads `latest` from the Maven metadata, and falls back to `0.11.15` if that fails.
* `IdeLauncher.launchIde(...)` creates fresh `config`, `system`, `plugins` and `log` directories under the sandbox
  dir, copies `.jar` plugins and unpacks `.zip` plugins, writes `idea.properties` and `idea.vmoptions` (the IDE's
  default VM options plus yours), and starts the IDE's launcher with `IDEA_PROPERTIES`/`IDEA_VM_OPTIONS` (or the
  product's equivalents) pointing at them. Defaults it adds: consent and privacy-policy suppression, non-native
  macOS file chooser, `idea.is.internal=true`. An optional `beforeLaunchAction` receives the final properties.
  From Java, call `IdeLauncher.INSTANCE.launchIde(...)` with the first five arguments; the function has
  `@JvmOverloads`.

`Ide` lists IDEA Community and Ultimate, CLion, WebStorm, RubyMine, PyCharm Professional and Community, and Rider.
IntelliJ IDEA Community is no longer released separately from 2025.3; use `IDEA_ULTIMATE` for current builds.

Examples: [`LauncherExampleTest.kt`](../ide-launcher/src/test/kotlin/com/intellij/remoterobot/launcher/LauncherExampleTest.kt),
[`LauncherJavaExampleTest.java`](../ide-launcher/src/test/java/com/intellij/remoterobot/launcher/LauncherJavaExampleTest.java).
The workflow [`runLauncherTest.yml`](../.github/workflows/runLauncherTest.yml) runs them on Windows on demand.

## Connect to an IDE on another machine

By default the server listens on `127.0.0.1` only. To reach it from elsewhere:

* **Preferred:** keep the default and forward the port, for example `ssh -L 8082:127.0.0.1:8082 ide-host`.
* Or start the IDE with `-Drobot-server.host.public=true` so it binds to `0.0.0.0`. Do this only on an isolated
  network: the server runs any code it is sent and has no authentication. See
  [Architecture](architecture.md#security-model).

Optional script encryption is described in [Configuration](configuration.md#encryption).

## Your first test

```kotlin
import com.intellij.remoterobot.RemoteRobot
import com.intellij.remoterobot.fixtures.CommonContainerFixture
import com.intellij.remoterobot.search.locators.byXpath
import com.intellij.remoterobot.stepsProcessing.StepLogger
import com.intellij.remoterobot.stepsProcessing.StepWorker
import com.intellij.remoterobot.utils.waitForIgnoringError
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.time.Duration

class WelcomeScreenTest {
    companion object {
        val robot = RemoteRobot("http://127.0.0.1:8082")

        @BeforeAll @JvmStatic
        fun setUp() {
            StepWorker.registerProcessor(StepLogger())
            // The IDE may still be starting; any successful JS call means the server is up
            waitForIgnoringError(Duration.ofMinutes(3)) { robot.callJs("true") }
        }
    }

    @Test
    fun welcomeScreenHasNewProjectButton() {
        val welcome = robot.find<CommonContainerFixture>(
            byXpath("Welcome frame", "//div[@class='FlatWelcomeFrame']"),
            Duration.ofSeconds(10),
        )
        val build: String = robot.callJs("com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild().asString()")
        println("Connected to $build")
        assert(welcome.findAllText().isNotEmpty())
    }
}
```

Next: [Writing tests](writing-tests.md).
