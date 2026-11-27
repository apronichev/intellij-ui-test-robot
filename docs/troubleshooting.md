# Troubleshooting

Start every investigation with three artifacts: the step log (register `StepLogger`), the hierarchy page at the
moment of failure (`GET /`), and `idea.log` from the sandbox.

## Connection

**`java.net.ConnectException: Failed to connect to /127.0.0.1:8082`**

* The IDE is not up yet. Wait with `waitForIgnoringError(Duration.ofMinutes(3)) { remoteRobot.callJs("true") }`.
* The port differs. Check `robot-server.port` on the IDE side (default `8580`) against the URL in the test.
* The plugin is not installed. Look for **Robot server** in **Settings → Plugins → Installed** of the test IDE, or for
  Ktor/Netty startup lines in `idea.log`.
* The server starts on `appFrameCreated`. An IDE stuck before its first frame (a license or agreement dialog
  before startup) never starts it. Add the [launch flags](configuration.md#ide-launch-flags).
* On Windows the example workflow connects to `http://localhost:8082`; try it if `127.0.0.1` does not answer.

**`java.net.SocketTimeoutException: timeout`** on a call

The call took longer than the client's 30 s read timeout. A script on the EDT is waiting for something that needs the
EDT, or a modal dialog opened inside the script. Post long work with `invokeLater` and wait on the client side, or
build `RemoteRobot` with an `OkHttpClient` that has a longer `readTimeout`.

## Clicks and typing do nothing

* **macOS:** allow the app that started the IDE (Terminal, iTerm, IntelliJ IDEA) under **System Settings → Privacy &
  Security → Accessibility**. Restart that app after granting.
* The IDE window is not in front, or another window (a notification, a second IDE) covers the component. The robot
  clicks screen coordinates.
* Someone used the mouse or keyboard during the run.
* A click arrived while the IDE was busy and was dropped. Retry "act and check" with `attempt { }`.
* On macOS, dialogs shown as sheets and the native file chooser are invisible to the robot; set
  `ide.mac.message.dialogs.as.sheets=false` and `ide.mac.file.chooser.native=false`.
* If OS input is unreliable in your environment, post Swing events from `runJs` instead
  ([how](writing-tests.md#real-input-synthetic-events-or-actions)).

## Lookups

**`Failed to find '<name>' by '<locator>' in 2s`**

* The default `find` timeout is 2 seconds with a 2 second polling interval. Pass a realistic timeout.
* The component is not showing. Invisible, zero-sized, or covered-by-a-card components are not in the model.
* The XPath is wrong. Open the hierarchy page in the state where the test fails and try the XPath in the editor there.
* You searched inside a container that does not contain the component. Popups and dialogs are separate windows;
  search them from `remoteRobot`, not from the frame.

**`Found more than one '<name>' ... N components found`**

Make the locator more specific (add `@accessiblename` or `@text`), scope it to a container, or use `findAll` and pick
one in code. Two IDE frames or a leftover dialog from an earlier test also cause this.

**`Unknown component id ...` / `the component is not available`**

The fixture is stale: the server evicted the id (more than 1000 lookups since) or the component was disposed. Look the
component up again. Expose children as getters rather than stored properties.

**`NoSuchElementException` from `findText`**

The text is not painted (yet), is scrolled out of the viewport, or differs (non-breaking spaces, ellipsis, mnemonics).
Print `findAllText().map { it.text }` to see what is there, and wrap the call in `waitFor { hasText(...) }`.

## JavaScript errors

| Message | Cause |
|---|---|
| `Script must return 'Serializable' but 'null' ...` | `callJs` script ended with `null`, `undefined`, or a statement without a value. Return a value, or use `runJs` |
| `Script must return 'Serializable' but '...' has type '...'` | Returned a Swing component, a `Project`, a JS object. Return a `String`, a number, a Java collection, or JSON |
| `ClassCastException` between `java.lang.Double` and `java.lang.Integer` | JS arithmetic produced a `Double`. Return a Java `int` or convert |
| `ReferenceError: "Foo" is not defined` / `TypeError: ... is not a function` | Class not visible to the script's class loader (a plugin class), or the API changed in this IDE version. See [class loading](javascript.md#reaching-classes-of-other-plugins) |
| `SyntaxError` | A spliced value broke the script (quotes, backslashes, newlines). JSON-encode values |
| `Check properties specified: 'robot.encryption.enabled' = 'true' ...` | The server expects encrypted scripts but received plain text; enable encryption on the test side too |

## Waiting

* `waitFor` fails on the first exception from its condition. Use `waitForIgnoringError` when the condition looks a
  component up.
* `CommonSteps.closeProject()` and `openProject()` return before the work is done. Wait for the frame to appear or
  disappear.
* `CommonSteps.waitForSmartMode()` waits for indexing only. Other background tasks (Maven import, Gradle sync) need
  their own wait, for example on a status bar progress component or on the IDE API.
* `CommonSteps.invokeAction()` silently does nothing for actions that open popups. Write the action call yourself and
  post it with `invokeLater`.

## Running on CI without a display

**Linux:** run the IDE and tests under Xvfb.

```bash
export DISPLAY=:99.0
Xvfb -ac :99 -screen 0 1920x1080x24 &
sleep 10
./gradlew :ui-test-example:runIdeForUiTests > build/idea.log &
# wait until http://127.0.0.1:8082 answers, then
./gradlew :ui-test-example:test
```

A window manager (the migration guide uses `fluxbox`) avoids focus problems with dialogs. See
[`runTest.yml`](../.github/workflows/runTest.yml) for Linux, macOS and Windows jobs and
[`runMigrationGuide.yml`](../.github/workflows/runMigrationGuide.yml) for Xvfb, a window manager and screen recording.

**macOS:** the example workflow runs on GitHub-hosted macOS runners. A self-hosted Mac needs the Accessibility
permission granted once, interactively, for the user that runs the jobs.

**Windows:** start the IDE with `start gradlew.bat :ui-test-example:runIdeForUiTests` so the step does not block.

Always wait for the server (for example with a URL health check) before starting tests, and upload `build/reports`
and the sandbox `log` directory when a job fails.

## Licensing and first-run dialogs

* **Ultimate features / paid IDEs:** activate the sandbox once with a JetBrains Account, pass
  `-Porg.jetbrains.intellij.platform.subscriptionKey=/path/to/idea.key`, or put an offline `idea.key` into the sandbox
  config directory. The key file has to come from an offline activation code (see the FAQ).
* **EAP builds ask for login:** add `-Deap.require.license=true` and provide a key as above.
* **Data sharing, privacy policy, Tip of the Day, Trust Project:** see the [launch flags](configuration.md#ide-launch-flags).
* **What's New, onboarding, or other first-run pages:** they depend on the IDE version. Close them in a
  `@BeforeAll` step, or find the property that disables them in that version.

More in the [example FAQ](../ui-test-example/README.md).

## Build problems in this repository

* **`:remote-fixtures:checkKotlinAbi` fails.** The public ABI of `remote-fixtures` no longer matches
  `api/remote-fixtures.api`. If the change is intended, run `./gradlew :remote-fixtures:updateKotlinAbi` and commit
  the dump; otherwise restore the old signature. See [Development](development.md#public-api-of-remote-fixtures).
* **No JDK 25 found.** Install a JDK 25 or point `org.gradle.java.installations.paths` at one; the root build does not
  download toolchains.
* **`Could not create task ':<module>:intellijPlatformDoctor'` / `Configuration with name 'intellijPlatformComposedJar'
  not found`** from `tasks --all` or IDE sync: a library module lost its
  `configurations.resolvable("intellijPlatformComposedJar")` line. Put it back (see
  [Development](development.md#toolchain)).
* **`Module 'com.intellij.remoterobot:remote-robot' has been rejected`** or a `-base.jar` in published artifacts: a
  library module applies the full `org.jetbrains.intellij.platform` plugin. Library modules must use
  `org.jetbrains.intellij.platform.base` (see [Development](development.md#toolchain)).
