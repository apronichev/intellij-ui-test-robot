# Architecture

This page follows a request from a test to a Swing component inside the IDE and back. For the endpoint list see
[HTTP API](http-api.md).

## The two processes

A Remote Robot setup is always two JVMs:

1. **The IDE JVM** runs the IDE, your plugin under test, and the `robot-server-plugin`.
2. **The test JVM** runs JUnit (or any other runner) with `remote-robot` and usually `remote-fixtures` on the classpath.

The test never touches Swing objects directly. Everything it holds is a proxy: a `RemoteComponent` with an id,
wrapped in a `Fixture`. Every action is an HTTP request. This is why the IDE can run on another machine or in a
container, and also why every call costs a round trip.

## Module dependency graph

```
remote-robot  ◀── remote-fixtures ◀── test-recorder ◀──┐
     ▲                                                 │
     └──────── robot-server-core ◀─────────────────────┴── robot-server-plugin
                     ▲
ide-launcher (no robot dependency in main; tests use remote-robot + remote-fixtures)
ui-test-example (tests use remote-robot + remote-fixtures; runIdeForUiTests installs robot-server-plugin)
```

`robot-server-core` and `test-recorder` depend on `remote-robot` because the client data classes
(`RemoteComponent`, `ObjectContainer`, `ExecuteScriptRequest`, `TextData`, the encryptors) are shared with the
server. Server-side text extraction code also lives in `remote-robot` under
`com.intellij.remoterobot.fixtures.dataExtractor.server` and `com.intellij.remoterobot.fixtures.server`, so
those packages compile against the IntelliJ Platform even though the client never runs them.

The library modules (`remote-robot`, `remote-fixtures`, `robot-server-core`, `test-recorder`) apply
`org.jetbrains.intellij.platform.base` only to compile against IDE classes. `robot-server-plugin` and
`ui-test-example` apply the full `org.jetbrains.intellij.platform` plugin because they build or run a plugin.
`ide-launcher` uses neither.

## Server startup

`robot-server-plugin/src/main/resources/META-INF/plugin.xml` registers
[`RobotServerStarter`](../robot-server-plugin/src/main/kotlin/com/intellij/remoterobot/RobotServerStarter.kt)
as an `AppLifecycleListener`. On `appFrameCreated` it:

1. Picks the host: `0.0.0.0` when `robot-server.host.public=true`, else `127.0.0.1`.
2. Picks the port from `robot-server.port`, defaulting to `8580`.
3. Calls `TextToKeyCache.init(...)`, which hooks into `com.intellij.BundleBase` so every localized string the
   IDE resolves from now on is remembered together with its bundle key.
4. Starts [`RobotServerImpl`](../robot-server-plugin/src/main/kotlin/com/intellij/remoterobot/RobotServerImpl.kt),
   an embedded Ktor server on Netty with Gson content negotiation.

The plugin also registers the `RecorderService` application service and the **Record UI Test** action.

`IdeRobot` is created lazily on the first request. It owns:

* a `SmoothRobot` (an AssertJ Swing `Robot` with smooth mouse movement),
* an `XpathSearcher`,
* a `RhinoJavaScriptExecutor`,
* a `LambdaLoader` for the deprecated lambda API,
* the component cache.

## The component cache and fixture lifetime

Every component the server returns is stored in an LRU map (1000 entries) under a fresh random UUID. The
entry is a `ComponentContext`: the component held through a `WeakReference`, the robot, a per-entry `objects` map
(this is the JS `local` map), and a log buffer.

Consequences you will meet in tests:

* **Every `find` creates a new id**, even for the same component. Two fixtures for one component have two
  different `local` maps.
* **Fixtures go stale.** If the component is garbage-collected, a call fails with
  `the component is not available`. If more than 1000 components were looked up since, the id is evicted and
  the call fails with `Unknown component id ...`. Look components up again rather than caching fixtures across
  UI transitions.
* `findAll` on a broad XPath such as `//div` fills the cache quickly and evicts older ids.

## Searching by XPath

[`XpathDataModelCreator`](../robot-server-core/src/main/kotlin/com/intellij/remoterobot/services/xpath/XpathDataModelCreator.kt)
builds a W3C DOM from the live Swing hierarchy on the EDT, every time a search runs:

* The roots are AssertJ Swing's `ExistingHierarchy().roots()` (showing windows), or the children of the
  container when the search is scoped to a fixture.
* A component is included only if it is visible, showing, and has a non-zero size (`IdeMenuBar` and
  `ActionMenu` are exempt from the size check). On macOS, when a `DialogWrapperPeerImpl` child is filtered out,
  its own children are attached to the parent instead.
* Children are sorted top to bottom, then left to right, using screen coordinates with a 10 px row tolerance.
* Each component becomes a `<div>` element whose attributes come from:
  * `class` (simple class name; anonymous classes use their superclass), `javaclass` (fully qualified),
    `classhierarchy` (superclasses up to `JComponent`, joined with ` -> `),
  * `hasfocus`,
  * every declared field on the class chain whose name contains `text`, `action`, `icon`, `title`, `caption`,
    ends with `name`, or equals `id`, `visible` or `enabled` (not listeners, not `*context`). The attribute name is
    the lowercased field name; `.svg` paths are shortened to the file name,
  * `accessiblename` and `tooltiptext` (including `HelpTooltip` titles),
  * `visible_text`: text painted by the component, joined with ` || `, for leaf components and `JBList`,
  * `<attr>.key` and `visible_text_keys`: bundle keys for the texts, when `TextToKeyCache` knows them.

The XPath is evaluated with the JDK's `javax.xml.xpath` against that DOM, and each matching element carries the
real `Component` as user data. A single-result search fails if zero or more than one element matches.

The same DOM, plus a little CSS and JavaScript, is what `GET /` serves as the hierarchy page.

Every search rebuilds the model by walking and reflecting over the visible UI on the EDT, so searches are not
free on a busy IDE. Scope them to a container fixture when you can.

## Running JavaScript

[`RhinoJavaScriptExecutor`](../robot-server-core/src/main/kotlin/com/intellij/remoterobot/services/js/RhinoJavaScriptExecutor.kt)
runs each script in a fresh Mozilla Rhino context (ES6 language level, optimization level 9) with:

* an application class loader that combines the robot-server plugin's loader and, when installed, the
  `com.jetbrains.performancePlugin` loader,
* `importPackage` for `java.awt`, `java.util`, `java.lang`, `org.assertj.swing.core`, `org.assertj.swing.fixture`,
* the variables `robot`, `log`, `global`, and for component-scoped calls `component`, `local` and `ctx`.

When `runInEdt` is `true`, the script runs through `GuiActionRunner` on the EDT inside a
`WriteIntentReadAction`. Otherwise it runs on the Netty request thread.

The result of a `callJs` must be non-null and `java.io.Serializable`. It is Java-serialized, sent as bytes inside
the JSON response, and deserialized on the client. See [JavaScript execution](javascript.md).

## Text extraction

`Fixture.findText`, `hasText` and `findAllText` do not look for text in component fields. The server paints the
component onto a fake `Graphics2D`
([`DataExtractorGraphics2d`](../remote-robot/src/main/kotlin/com/intellij/remoterobot/fixtures/dataExtractor/server/DataExtractorGraphics2d.kt))
that records every `drawString`/`drawChars`/glyph call with its coordinates. The client receives a list of
`TextData(text, point, bundleKey)` and can click at the recorded point.

If the component sits in a `JViewport`, the viewport is painted instead, so only the visible part is read.

## Clicking and typing

`ComponentFixture.click()` and friends run `robot.click(component)` in JavaScript. `SmoothRobot` moves the real
mouse pointer in 20 logarithmic steps to the component's visible centre (scrolling it into view first), waits
30 ms, then clicks through AssertJ Swing's `BasicRobot`, which uses `java.awt.Robot`.

These are OS-level events. The IDE window has to be on top and focused, the OS must allow input synthesis
(macOS Accessibility permission), and nothing else may use the mouse while tests run. Keyboard helpers
(`Keyboard.enterText`, `hotKey`, `key`) go the same way.

## The deprecated lambda API

Before JavaScript, Kotlin lambdas were shipped to the IDE: `pack()` serializes the lambda object, reads the
`.class` files of the lambda and its sibling classes from the test classpath, and sends both
(`ObjectContainer`). On the server `LambdaLoader` defines the classes in a throwaway class loader and
deserializes the object. This works only from Kotlin, breaks easily on captured variables, and is deprecated
everywhere (`LambdaApi`, `byLambda`, `Fixture.execute { }`). Some code still uses it internally:
`RemoteText.click`, `RelativeLocators`, `ComboBoxFixture.byLabel`, `JTextFieldFixture.byLabel`.

## Encryption

`EncryptorFactory` returns an AES encryptor when `robot.encryption.enabled=true`, otherwise a no-op. Only the
`script` field of JavaScript requests is encrypted (AES/ECB/PKCS5, key derived with PBKDF2 from the password,
salted with the password itself). XPath queries, responses, screenshots and lambda payloads are not. Treat it as
obfuscation, not as a security boundary. See [Configuration](configuration.md#encryption).

## Security model

The robot server executes arbitrary JavaScript with full access to the IDE JVM, and it deserializes Java objects
and loads classes sent by the client. Anyone who can reach the port can run any code as the IDE user. There
is no authentication. Keep the default `127.0.0.1` binding, or put the port behind a private network or an SSH
tunnel. Never install the robot-server plugin in an IDE used for anything other than testing.

## Test recorder

`test-recorder` adds a frame titled **UI Test Recorder** (action **Record UI Test**). While open it installs an
`IdeEventQueue` dispatcher. On Shift/Ctrl/Meta+click (or any click in **Record Mode**) it generates an XPath
for the clicked component with `LocatorGenerator`, which tries, in order, a unique locator for the component, a
unique parent plus a non-unique child, and a full path from the nearest unique ancestor. The steps become Kotlin
code shown in the frame and served at `GET /recorder`. See
[Writing tests](writing-tests.md#recording-steps-with-the-test-recorder).

## Other entry points

[`LuxComponentParser`](../robot-server-core/src/main/kotlin/com/intellij/remoterobot/services/lux/LuxComponentParser.kt)
exposes the hierarchy, XPath search, `callJs` and text extraction for a single root component without HTTP.
It is used by remote-development tooling; tests do not need it.
