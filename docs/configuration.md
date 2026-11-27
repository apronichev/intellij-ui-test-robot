# Configuration

## Robot server (IDE JVM system properties)

| Property | Default | Effect |
|---|---|---|
| `robot-server.port` | `8580` | Port of the HTTP server. The example uses `8082`; `:robot-server-plugin:runIde` uses `8080` |
| `robot-server.host.public` | `false` | `true` binds to `0.0.0.0` instead of `127.0.0.1`. Read the [security model](architecture.md#security-model) first |
| `robot.encryption.enabled` | `false` | `true` makes the server decrypt JavaScript scripts with the password below |
| `robot.encryption.password` | none | Encryption password; required when encryption is enabled |

Pass them as `-D` JVM arguments to the IDE: `jvmArgumentProviders` / `systemProperty` in the Gradle run task, or
`additionalProperties` in `IdeLauncher.launchIde` (these end up in `idea.properties`, which the IDE turns into
system properties).

## Test JVM system properties

| Property | Used by | Effect |
|---|---|---|
| `robot.encryption.enabled` | `RemoteRobot` | `true` makes the client encrypt scripts. Without it the client sends plain text even if you pass a secret |
| `robot.encryption.password` | `RemoteRobot` | Password, unless passed as the `secret` constructor argument |
| `remote-robot-url` | example `RemoteRobotExtension` | Server URL, default `http://127.0.0.1:8082` |
| `debug-retrofit=enable` | example `RemoteRobotExtension` | Adds an OkHttp logging interceptor that prints request and response bodies |

The last two belong to the example code, not to the library. Copy the extension if you want them.

## Encryption

Encryption hides script text from someone who can read the traffic but cannot reach the port. It does not
authenticate the client and does not protect XPath queries, responses or screenshots. Prefer an SSH tunnel.

To enable it, set **both** properties on **both** sides:

```kotlin
// plugin project, IDE side
intellijPlatformTesting.runIde.register("runIdeForUiTests") {
    task {
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-Drobot.encryption.enabled=true", "-Drobot.encryption.password=my secret")
        })
    }
}

// test side
tasks.test {
    systemProperty("robot.encryption.enabled", "true")
    systemProperty("robot.encryption.password", "my secret")
}
```

Mismatches show up as server errors: `Check properties specified: 'robot.encryption.enabled' = 'true', ...` (the
server expected ciphertext and got plain text) or `Wrong password specified in 'robot.encryption.password'`.

## IDE launch flags

Flags that remove dialogs and OS integrations the robot cannot handle. All are IDE JVM system properties.

| Property | Value | Why |
|---|---|---|
| `jb.privacy.policy.text` | `<!--999.999-->` | Marks the privacy policy as accepted, so the agreement dialog does not appear |
| `jb.consents.confirmation.enabled` | `false` | No data-sharing consent dialog |
| `ide.show.tips.on.startup.default.value` | `false` | No Tip of the Day |
| `idea.trust.all.projects` | `true` | No **Trust Project** dialog |
| `ide.mac.message.dialogs.as.sheets` | `false` | macOS sheets are not Swing components the robot can see |
| `ide.mac.file.chooser.native` | `false` | Native macOS file chooser is invisible to the robot (ide-launcher also sets `native.mac.file.chooser.enabled=false`) |
| `jbScreenMenuBar.enabled`, `apple.laf.useScreenMenuBar` | `false`, `false` | Keep the main menu inside the frame on macOS |
| `eap.require.license` | `true` | EAP builds accept a license file instead of requiring a JetBrains Account login |
| `ide.experimental.ui.onboarding`, `ide.newUsersOnboarding` | `false` | No onboarding tours (used by the migration guide) |
| `idea.is.internal` | `true` | Internal mode; ide-launcher sets it by default |

For a license, either activate the sandbox interactively once, pass
`-Porg.jetbrains.intellij.platform.subscriptionKey=/path/to/idea.key` to the Gradle plugin, or put the `.key`
file into the sandbox config directory. See the [example FAQ](../ui-test-example/README.md#pass-ide-license).

## Gradle properties of this repository

| Property | Where | Effect |
|---|---|---|
| `ideVersion` | `gradle.properties` (`2026.3`) | IntelliJ IDEA version every module compiles against and `ui-test-example` runs |
| `localIdePath` | command line, `-PlocalIdePath=...` | Use an installed IDE instead of downloading `ideVersion` |
| `rr_main_version`, `rr_build` | `gradle.properties` (`0.11`, `24`) | Published version `<main>.<build>` |
| `org.jetbrains.intellij.platform.subscriptionKey` | command line | Offline key for the sandbox IDE, consumed by the IntelliJ Platform Gradle Plugin |

## Environment variables used by the build

| Variable | Effect |
|---|---|
| `RUN_NUMBER` | Appended to the version: `0.11.24.<RUN_NUMBER>` (set by the master publishing workflow) |
| `SNAPSHOT` | When set, `robot-server-plugin` gets version `0.0.1-SNAPSHOT` |
| `SPACE_ACTOR`, `SPACE_TOKEN` | Credentials for the public Maven repository (`SpacePublic`) |
| `SPACE_INTERNAL_ACTOR`, `SPACE_INTERNAL_TOKEN` | Credentials for the internal Maven repository (`SpaceInternal`) |

## Client defaults worth knowing

| Setting | Value | Where |
|---|---|---|
| HTTP read timeout | 30 s | `DefaultHttpClient` |
| `find` timeout | 2 s (`RemoteRobot`, `ContainerFixture`), 5 s (`CommonContainerFixture` helpers, `fixtures.component`), 15 s (`utils.component`) | `SearchContext.kt`, `CommonContainerFixture.kt`, `ComponentFixtureUtils.kt`, `RecorderUtils.kt` |
| `waitFor` | 5 s duration, 2 s interval | `RepeatUtils.kt` |
| Server component cache | 1000 most recent lookups | `IdeRobot` |
| Bundle key cache | 10 000 texts | `TextToKeyCache` |
