# JavaScript execution

Most of what a Remote Robot test knows about the IDE comes from JavaScript that runs inside the IDE JVM. The
server uses [Mozilla Rhino](https://github.com/mozilla/rhino), which lets JavaScript call any Java class the
script's class loader can see.

## The four calls

| Call | Runs | Returns |
|---|---|---|
| `remoteRobot.runJs(script, runInEdt = false)` | Without a component | nothing |
| `remoteRobot.callJs<T>(script, runInEdt = false)` | Without a component | the script's last value |
| `fixture.runJs(script, runInEdt = false)` | With `component` bound to the fixture's component | nothing |
| `fixture.callJs<T>(script, runInEdt = false)` | With `component` bound | the script's last value |

`remoteRobot.runJs(fixture, script)` and `remoteRobot.callJs(fixture, script)` are the same as the fixture
methods. `execute(...)` and `retrieve(...)` with a script are deprecated aliases.

```kotlin
val build: String = remoteRobot.callJs("com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild().asString()")

val projectName: String = ideaFrame.callJs("component.getProject().getName()")

textField.runJs("component.setText('hello')", true)
```

The result of a script is the value of its last expression statement, as in a REPL. Do not write `return` at the top
level.

## What a script can see

| Name | Available | Value |
|---|---|---|
| `robot` | always | The server's `SmoothRobot`, an [`org.assertj.swing.core.Robot`](https://www.javadoc.io/doc/org.assertj/assertj-swing/latest/org/assertj/swing/core/Robot.html) |
| `log` | always | A logger whose `info`, `warn`, `error` messages are returned with the response and logged by the client |
| `global` | always | A `Map<String, Object>` shared by all scripts for the server's lifetime |
| `component` | fixture calls | The `java.awt.Component` behind the fixture |
| `local` | fixture calls | A `Map<String, Object>` private to this fixture's component id |
| `ctx` | fixture calls | Same object as `local` (older name, used by some fixtures) |

These packages are imported before your script runs: `java.awt`, `java.util`, `java.lang`,
`org.assertj.swing.core`, `org.assertj.swing.fixture`. So `Point`, `MouseButton`, `Thread`, `JTreeFixture` work
without a prefix. For anything else, use the full name or import it:

```javascript
importClass(com.intellij.openapi.application.ApplicationManager)
importPackage(com.intellij.openapi.fileEditor)
```

The language level is ES6 (`let`, `const`, arrow functions, `for...of`, template literals).

## Threading: `runInEdt`

* `runInEdt = false` (default): the script runs on the HTTP server's worker thread. Fine for reading simple values,
  calling thread-safe services, and posting work to the EDT yourself.
* `runInEdt = true`: the script runs on the Event Dispatch Thread inside a write-intent read action. Use it to touch
  Swing components and for IDE APIs that require the EDT or a read action.

The call blocks until the script finishes. A script on the EDT freezes the IDE for as long as it runs, so never wait
inside it for something that itself needs the EDT; that deadlocks until the HTTP read timeout (30 s by default)
gives up on the client side.

To do something that needs a write action or opens a modal dialog, post it and return immediately:

```javascript
const app = com.intellij.openapi.application.ApplicationManager.getApplication()
app.invokeLater(new java.lang.Runnable({
    run: function () {
        // runs later on the EDT
    }
}), com.intellij.openapi.application.ModalityState.nonModal())
```

Then wait on the client with `waitFor { }` for the effect.

## Return values

`callJs` returns `T : java.io.Serializable`. The server Java-serializes the value and the client deserializes it, so:

* The value must be non-null and serializable. `null`, `undefined` or a non-serializable object (a Swing
  component, a `Project`, a JS object) fail with
  `Script must return 'Serializable' but '...' has type '...'`.
* Java values returned from Java methods keep their type: `String`, `Integer`, `Boolean`, `Point`, `ArrayList`,
  arrays of serializable types, `byte[]`.
* JavaScript strings come back as Java strings. JavaScript arithmetic produces numbers that Rhino may represent as
  `java.lang.Double`; if the client expects `Int` and gets a `Double`, the cast fails. Return a value that came
  from a Java method, or convert explicitly (`java.lang.Integer.valueOf(x)`).
* To return a list or a structure, build a Java collection, or return JSON text and parse it on the client:

  ```kotlin
  val rows: ArrayList<String> = tree.callJs("""
      const result = new java.util.ArrayList()
      for (let i = 0; i < component.getRowCount(); i++) result.add(String(component.getPathForRow(i).getLastPathComponent()))
      result
  """, true)
  ```

* Convert Java strings with `String(...)` before comparing or concatenating them in JS, as the scripts in this
  repository do. A wrapped `java.lang.String` is a Java object, not a JS string, and two of them compared with `==`
  can be unequal even when the text is the same.

## Errors

An exception thrown in the script, or by Java code it calls, comes back as an `IdeaSideException` whose message is
the server-side exception message. Rhino errors include a line number in a source named `js`. The server puts
seven lines (a blank line, the imports, another blank line) before your script, so line 8 is your first line.

Throw your own errors to make failures readable:

```javascript
const action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction('EditorPaste')
if (!action) throw new Error('EditorPaste is not registered')
```

## Keeping state: `global` and `local`

```kotlin
remoteRobot.runJs("global.put('greeting', 'Hello from Idea')")
val greeting: String = remoteRobot.callJs("global.get('greeting')")
```

`global` can hold anything, including JS objects with functions, which lets you define helpers once per run:

```kotlin
remoteRobot.runJs("""
    importPackage(com.intellij.openapi.application)
    global.put('steps', {
        buildNumber: () => ApplicationInfo.getInstance().getBuildNumber(),
    })
""")
val build: String = remoteRobot.callJs("String(global.get('steps').buildNumber())")
```

`local` belongs to one component id. Fixtures use it to set up server-side helpers once in `init` and reuse them:

```kotlin
class FrameFixture(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    ContainerFixture(remoteRobot, remoteComponent) {
    init {
        runJs("local.put('id', java.util.UUID.randomUUID().toString())")
    }
    val id: String get() = callJs("local.get('id')")
}
```

Two fixtures found for the same component have different ids and therefore different `local` maps. `global`
outlives tests; clear what you put there if a later test could be confused by it.

## Reaching classes of other plugins

Scripts run with the robot-server plugin's class loader, which sees the IntelliJ Platform and the robot server's own
libraries. It does **not** see your plugin's classes, or those of bundled plugins such as Java or Git, by name.
(The performance-testing plugin's loader is added when that plugin is installed.)

Two ways around it:

```javascript
// 1. Through the plugin's class loader
const id = com.intellij.openapi.extensions.PluginId.getId('org.example.myplugin')
const loader = com.intellij.ide.plugins.PluginManagerCore.getPlugin(id).getPluginClassLoader()
const MyService = loader.loadClass('org.example.myplugin.MyService')

// 2. Through an object you already have from that plugin
const manager = session.getDebugProcess().getDebuggerSession().getProcess().getManagerThread()
const Priority = manager.getClass().getClassLoader().loadClass('com.intellij.debugger.impl.PrioritizedTask$Priority')
```

Calling methods on objects you already hold works without this, because Rhino uses the object's runtime class.

## Passing values into scripts

Scripts are strings, so values you splice in must be valid JavaScript literals. Quotes, backslashes and newlines in
paths or user text break naive templates. Encode strings as JSON:

```kotlin
private fun js(value: String): String = Gson().toJson(value)

frame.callJs<Boolean>("String(component.getProject().getBasePath()) == ${js(projectPath)}")
```

On Windows, paths contain backslashes, so `"$path"` inside a script is a bug waiting to happen.

## Recipes

```kotlin
// Is indexing running? (true when no project is open)
val dumb: Boolean = ideaFrame.callJs("""
    const helper = com.intellij.openapi.wm.impl.ProjectFrameHelper.getFrameHelper(component)
    const project = helper ? helper.getProject() : null
    project ? com.intellij.openapi.project.DumbService.isDumb(project) : true
""", true)

// Is my plugin loaded?
val loaded: Boolean = remoteRobot.callJs("""
    const id = com.intellij.openapi.extensions.PluginId.getId('org.example.myplugin')
    const plugin = com.intellij.ide.plugins.PluginManagerCore.getPlugin(id)
    plugin != null && plugin.isEnabled()
""")

// Run an action in the context of a component, the way a shortcut would
textEditor.runJs("""
    const action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction('EditorSelectAll')
    const context = com.intellij.ide.DataManager.getInstance().getDataContext(component)
    const event = com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
        action, null, com.intellij.openapi.actionSystem.ActionPlaces.UNKNOWN, context)
    com.intellij.openapi.actionSystem.ex.ActionUtil.performActionDumbAwareWithCallbacks(action, event)
""", true)

// Read a system property of the IDE JVM (remote-fixtures helper)
val headless = remoteRobot.getSystemProperty("java.awt.headless")
val buildNumber = remoteRobot.getIdeBuildNumber()
```

IDE APIs change between versions. A script that works on 2026.3 may need adjusting on another release, and the
compiler will not tell you: keep IDE-specific JS in page-object methods so there is one place to fix.

## TypeScript declarations

[`remote-robot/src/main/resources/api/ContextApi.ts`](../remote-robot/src/main/resources/api/ContextApi.ts) declares
`robot`, `component`, `log`, `local` and `global` with the AssertJ Swing `Robot` methods. It is reference material for
editors; nothing loads it at runtime.

The `@Language("JS")` annotations on `runJs`/`callJs` give IntelliJ IDEA syntax highlighting and completion for the
script strings.
