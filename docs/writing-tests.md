# Writing tests

1. [Connecting](#connecting)
2. [Locators](#locators)
3. [Finding components](#finding-components)
4. [Page objects](#page-objects)
5. [Waiting](#waiting)
6. [Mouse and keyboard](#mouse-and-keyboard)
7. [Reading text](#reading-text)
8. [Screenshots](#screenshots)
9. [Step logging](#step-logging)
10. [Ready-made steps](#ready-made-steps)
11. [Keeping tests independent](#keeping-tests-independent)
12. [Collecting evidence on failure](#collecting-evidence-on-failure)
13. [Finding locators: the hierarchy page](#finding-locators-the-hierarchy-page)
14. [Recording steps with the test recorder](#recording-steps-with-the-test-recorder)
15. [Using the library from Java](#using-the-library-from-java)

## Connecting

```kotlin
val remoteRobot = RemoteRobot("http://127.0.0.1:8082")
```

The full constructor is `RemoteRobot(robotServerUrl, okHttpClient = DefaultHttpClient.client, secret = null)`.

* The default OkHttp client has a 30 second read timeout. A long `callJs` (one that waits inside the IDE) needs a
  client with a longer timeout.
* Pass your own client to add an `HttpLoggingInterceptor` and see every request. The example's
  [`RemoteRobotExtension`](../ui-test-example/src/test/kotlin/org/intellij/examples/simple/plugin/utils/RemoteRobotExtension.kt)
  does this when the `debug-retrofit=enable` system property is set.
* `secret` is the encryption password. It is used only when `robot.encryption.enabled=true` is set in the
  **test** JVM too. See [Configuration](configuration.md#encryption).

`RemoteRobot` is cheap and stateless on the client; one instance per suite is enough. A JUnit 5
`ParameterResolver` that hands it to test methods (as in the example) keeps tests short.

### Waiting for the IDE

`runIdeForUiTests` returns control long before the IDE can answer. Wait for a successful round trip first:

```kotlin
waitForIgnoringError(Duration.ofMinutes(3)) { remoteRobot.callJs("true") }
```

A successful call means the server is up, not that indexing is finished or that a project is open. Wait for
those separately (see [Ready-made steps](#ready-made-steps)).

`RemoteRobot.os`, `isMac()`, `isWin()`, `isLinux()` report the IDE's operating system, which is not always the
test's.

## Locators

A `Locator` has a human-readable description, used in logs and error messages, and the actual query.

```kotlin
import com.intellij.remoterobot.search.locators.byXpath

byXpath("//div[@class='JButton' and @text='OK']")              // description = the xpath
byXpath("OK button", "//div[@class='JButton' and @text='OK']") // custom description
```

XPath runs against an XML model of the visible Swing tree in which every component is a `<div>`. The attributes
you can use:

| Attribute | Content | Example |
|---|---|---|
| `class` | Simple class name (anonymous classes: their superclass) | `@class='ProjectViewTree'` |
| `javaclass` | Fully qualified class name | `@javaclass='com.intellij.ui.components.JBList'` |
| `classhierarchy` | Superclasses up to `JComponent`, joined with ` -> ` | `contains(@classhierarchy, 'javax.swing.JTree ')` |
| `accessiblename` | Accessible name, usually the most stable choice | `@accessiblename='New Project'` |
| `tooltiptext` | Tooltip, including `HelpTooltip` titles | `@tooltiptext='Run'` |
| `visible_text` | Text painted by a leaf component, parts joined with ` \|\| ` | `contains(@visible_text, 'Main.java')` |
| `text`, `title`, `name`, `myaction`, `defaulticon`, ... | Field values whose names contain `text`, `title`, `action`, `icon`, `caption`, end with `name`, or are `id`, `visible`, `enabled`. Icon paths are reduced to the file name | `@defaulticon='execute.svg'`, `@title='Settings'` |
| `hasfocus` | `true` or `false` | `@hasfocus='true'` |
| `<attr>.key`, `visible_text_keys` | Message bundle key for the text, when known | `@accessiblename.key='action.NewProject.text'` |

Which fields exist depends on the component class, so check the [hierarchy page](#finding-locators-the-hierarchy-page)
for the real attribute names.

Tips:

* Prefer `class` + `accessiblename`, or `class` + `text`. Avoid positional paths (`/div[3]/div[1]`): any layout change
  breaks them.
* `visible_text` is available only for components without visible children (and for `JBList`), and only while
  they are on screen.
* Bundle-key attributes make a locator independent of the UI language, but a key is recorded only after the
  IDE has resolved that message at least once since startup.
* Use `contains(@classhierarchy, 'javax.swing.JTree ')` (note the trailing space) to match any subclass.

### Locator helpers

[`Locators`](../remote-fixtures/src/main/kotlin/com/intellij/remoterobot/utils/Locators.kt) in `remote-fixtures`
builds common XPaths for you:

```kotlin
import com.intellij.remoterobot.utils.Locators
import com.intellij.remoterobot.utils.Locators.XpathProperty.*

Locators.byType(JTree::class.java)                         // the class or any subclass
Locators.byType("com.intellij.ui.treeStructure.Tree")
Locators.byProperties(ACCESSIBLE_NAME to "New Project", SIMPLE_CLASS_NAME to "JButton")
Locators.byPropertiesContains(TEXT to "Main")
Locators.byTypeAndProperties(JButton::class.java, TEXT to "OK")
Locators.byTypeAndPropertiesContains(JCheckBox::class.java, TEXT to "sample")
```

`XpathProperty` covers `@accessiblename`, `@javaclass`, `@defaulticon`, `@class`, `@classhierarchy`,
`@visible_text` and `@tooltiptext`. Most fixtures in `remote-fixtures` also have locator factories such as
`JButtonFixture.byText("OK")` (see [Fixtures reference](fixtures.md)).

`byLambda(...)` locators still exist but are deprecated: they work only from Kotlin and ship compiled classes to
the IDE.

## Finding components

```kotlin
val ok: ComponentFixture = remoteRobot.find(byXpath("//div[@text='OK']"))           // Kotlin, reified
val ok2 = remoteRobot.find(ComponentFixture::class.java, byXpath("//div[@text='OK']"), Duration.ofSeconds(5))
val buttons: List<JButtonFixture> = remoteRobot.findAll(byXpath("//div[@class='JButton']"))
```

`find` semantics:

* It succeeds only when **exactly one** component matches. Zero matches and several matches both fail, after the
  timeout, with `Failed to find '<name>' by '<description>' in Ns` or `Found more than one '<name>' ... N components found`.
* The default timeout is **2 seconds**, and the polling interval is also 2 seconds. A default `find` therefore looks
  once or twice. Pass a longer timeout for anything that appears after an action.
* It is logged as a step: `Search '<fixture name>' by '<locator description>'`.

`findAll` does not wait. It returns whatever matches right now, possibly an empty list.

### Scoping

`ContainerFixture` has the same `find`/`findAll` methods, which search only inside that component. This is faster,
and it makes locators shorter and less ambiguous:

```kotlin
val dialog = remoteRobot.find<ContainerFixture>(byXpath("//div[@class='MyDialog' and @title='New Project']"), Duration.ofSeconds(10))
dialog.find<ComponentFixture>(byXpath("//div[@text='Create']")).click()
```

An XPath starting with `//` inside a container still matches only the container's descendants.

### Shorthands

| Call | Module | Timeout |
|---|---|---|
| `SearchContext.component(xpath: String, timeout)` in `com.intellij.remoterobot.utils` | `remote-robot` | 15 s |
| `SearchContext.component(locator: Locator, timeout)` in `com.intellij.remoterobot.fixtures` | `remote-fixtures` | 5 s |
| `SearchContext.components(locator)` | `remote-fixtures` | no wait |
| `CommonContainerFixture.button(...)`, `textField(...)`, `jTree(...)`, ... | `remote-fixtures` | 5 s |
| `RemoteRobot.hasSingleComponent(locator)`, `hasAnyComponent(locator)` (also on `ContainerFixture`) | `remote-fixtures` | no wait |

## Page objects

A fixture is a class with the constructor `(RemoteRobot, RemoteComponent)`. The library creates fixtures
reflectively, so the class and the constructor must be public, and an inner class must be static (in Kotlin, a
nested class without `inner`).

```kotlin
@FixtureName("Welcome Frame")                                    // used in step logs
@DefaultXpath("type", "//div[@class='FlatWelcomeFrame']")         // used by find<WelcomeFrame>() without a locator
class WelcomeFrame(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent) {

    // A getter, not a val with an initializer: it searches again every time
    val newProjectButton
        get() = button(byXpath("New Project", "//div[@accessiblename='New Project' and @class='JButton']"))

    val moreActions
        get() = button(byXpath("More Actions", "//div[@accessiblename='More Actions']"))
}

fun RemoteRobot.welcomeFrame(function: WelcomeFrame.() -> Unit) {
    find<WelcomeFrame>(Duration.ofSeconds(10)).apply(function)
}

// in a test
remoteRobot.welcomeFrame {
    newProjectButton.click()
}
```

Choose the base class by what the page object needs:

| Base class | Adds |
|---|---|
| `Fixture` | Text extraction, screenshots, `runJs`/`callJs`, focus and visibility properties |
| `ComponentFixture` | Mouse actions and colours |
| `ContainerFixture` | `find`/`findAll` inside the component |
| `CommonContainerFixture` (remote-fixtures) | Shortcuts for buttons, labels, fields, combo boxes, trees, lists, menus, editors, popups |

Guidelines:

* Expose child components as **getters** that search each time. A stored fixture may point to a component the IDE
  has already replaced ([why](architecture.md#the-component-cache-and-fixture-lifetime)).
* Put IDE knowledge (how to tell that indexing finished, how to open a file) into page-object methods using
  `callJs`, as `IdeaFrame.isDumbMode()` and `openFile()` do in
  [`IdeaFrame.kt`](../ui-test-example/src/test/kotlin/org/intellij/examples/simple/plugin/pages/IdeaFrame.kt).
* Fixture `init` blocks may run JS (several `remote-fixtures` classes do), so creating a fixture can cost a round trip.
* Kotlin extension functions with receiver lambdas (`idea { ... }`, `dialog("New Project") { ... }`) read well and
  keep the scope explicit.

## Waiting

UI tests fail mostly on timing. Wait for the state you need instead of sleeping.

```kotlin
import com.intellij.remoterobot.utils.waitFor
import com.intellij.remoterobot.utils.waitForIgnoringError

waitFor(Duration.ofSeconds(10)) { editor.text.contains("main") }

waitFor(
    duration = Duration.ofMinutes(1),
    interval = Duration.ofMillis(500),
    description = "console to print the result",    // makes it a logged step
    errorMessage = "No output",
) { console.hasText("2.0") }

// Exceptions inside the condition count as "not yet" (for example, the component is not there yet)
waitForIgnoringError(Duration.ofSeconds(30)) { remoteRobot.find<ComponentFixture>(okButton).isShowing }

// Return a value together with the condition
val row = waitFor<Int>(Duration.ofSeconds(5)) { tree.collectRows().indexOf("src").let { (it >= 0) to it } }
```

| Function | Behaviour |
|---|---|
| `waitFor(duration = 5s, interval = 2s, description, errorMessage, condition)` | Polls until `true`. An exception from the condition fails immediately. Throws `WaitForConditionTimeoutException` |
| `waitFor(duration, interval, description, errorMessageSupplier, condition)` | Same, with a lazily built message |
| `waitFor<R>(duration, ...) { condition to value }` | Returns `value` once `condition` is true. Give the type argument explicitly, or the call is ambiguous with the `Boolean` overloads |
| `waitForIgnoringError(duration = 5s, interval = 2s, ...)` | Like `waitFor`, but exceptions mean `false` |
| `repeatInTime(duration, interval = 500ms) { }` | Returns `true`/`false` instead of throwing |
| `attempt(tries = 2) { n -> }` | Re-runs a block on exception, 500 ms apart; throws `OutOfAttemptsException` |
| `tryTimes(tries, onError, onFinalError, finalException) { n -> }` | The general form of `attempt` |

The default interval of 2 seconds is coarse. Pass a shorter interval for short waits.

Retrying an action is sometimes the right call: a click can be swallowed while the IDE is busy, and nothing
reports it. Wrap "act, then check, throw if not done" in `attempt { }` rather than adding sleeps.

## Mouse and keyboard

### ComponentFixture

```kotlin
fixture.click()                     // left click in the visible centre
fixture.doubleClick()
fixture.rightClick()
fixture.rightDoubleClick()
fixture.click(Point(10, 5))         // component-relative coordinates
fixture.doubleClick(Point(10, 5)); fixture.rightClick(Point(10, 5)); fixture.rightDoubleClick(Point(10, 5))
fixture.moveMouse(); fixture.moveMouse(Point(10, 5))
fixture.getBackgroundColor(); fixture.getForegroundColor()
```

`Fixture` also has `isShowing`, `hasFocus`, `isFocusOwner`, `locationOnScreen` (all read on the EDT) and
`componentHashCode`.

These calls move the real pointer and click through `java.awt.Robot`
([details](architecture.md#clicking-and-typing)).

### Keyboard

```kotlin
import com.intellij.remoterobot.utils.keyboard
import java.awt.event.KeyEvent.*

remoteRobot.keyboard {
    enterText("Hello")                      // types character by character, 50 ms apart
    enterText("fast", delayBetweenCharsInMs = 0)
    enter(); escape(); up(); down(); backspace()
    key(VK_F2)
    hotKey(VK_SHIFT, VK_F10)                // presses in order, releases in reverse
    selectAll()                             // Cmd+A on macOS, Ctrl+A elsewhere
    pressing(VK_SHIFT) { down(); down() }
    doubleKeyPress(VK_SHIFT)                // Search Everywhere; uses osascript on macOS
}
```

`fixture.keyboard { }` does the same; it does not focus the fixture first. Click the target before typing.

### Real input, synthetic events, or actions

There are three ways to make the IDE do something, from most to least realistic:

1. **Real OS input** (`click()`, `keyboard { }`). Closest to a user, and the most fragile: it needs focus, a
   visible window, input permission, and a quiet machine.
2. **Swing events posted to the component** from `runJs`, for example `MouseEvent`s on the system event queue or
   `KeyEvent.KEY_TYPED` dispatched to a text field. Independent of window stacking and OS permissions. The
   [`DebugFirstJavaAppTest`](../ui-test-example/src/test/kotlin/org/intellij/examples/simple/plugin/DebugFirstJavaAppTest.kt)
   helpers `clickUi`, `typeUi`, `clickListRow` and `clickTreeRow` show how.
3. **IDE actions and APIs** called from `runJs` (`ActionManager`, `FileEditorManager`, ...). Fast and robust, but they
   skip the UI path a user takes. Use them for setup and assertions, not for the behaviour under test.

## Reading text

Text extraction paints the component off-screen and records every string drawn, with its position. It finds text
regardless of which field or renderer holds it.

```kotlin
import com.intellij.remoterobot.fixtures.dataExtractor.*

welcomeFrame.hasText("New Project")
welcomeFrame.hasText(startsWith("IntelliJ IDEA"))
welcomeFrame.findText("New Project").click()          // clicks at the text's position
welcomeFrame.findText(contains("Project")).doubleClick()
welcomeFrame.findText(matches("Version \\d+.*")).rightClick()
welcomeFrame.findText(byKey("action.NewProject.text")).moveMouse()
val all: List<String> = welcomeFrame.findAllText().map { it.text }
val points = welcomeFrame.findAllText("src").map { it.point }
```

* Predicates: `startsWith`, `contains`, `endsWith`, `matches` (whole-string regex), `byKey` (bundle key). Any
  `(TextData) -> Boolean` or `Predicate<TextData>` works too.
* `findText` takes the first match and throws `NoSuchElementException` if there is none. Wrap it in
  `waitFor { hasText(...) }` when the text appears later.
* Each call re-reads the component. In a viewport only the visible part is read.
* `extractData()` returns the raw `List<TextData>` (text, point, bundle key).
* Kotlin delegates: `val ok by txt("OK")`, `val rows by allTxt { it.text.endsWith(".java") }`.

## Screenshots

```kotlin
val screen: BufferedImage = remoteRobot.getScreenshot()     // the whole screen, through java.awt.Robot
val part: BufferedImage = fixture.getScreenshot()            // the component's screen rectangle
val painted: BufferedImage = fixture.getScreenshot(true)     // component.paint() into an image; works when covered or off-screen
ImageIO.write(screen, "png", File("build/reports/screen.png"))
```

## Step logging

`step(title) { ... }` names a block. Registered `StepProcessor`s are called before, on success, on failure, and after
it. Nothing is logged until you register a processor.

```kotlin
import com.intellij.remoterobot.stepsProcessing.*

StepWorker.registerProcessor(StepLogger())   // once per JVM; logs through SLF4J logger "logger" with indentation

step("Create the project") {
    step("Open the wizard") { welcome.newProjectButton.click() }
    val name = step("Read the project name") { idea.projectName }
}
```

The library itself wraps `find`, `findAll`, clicks and many fixture methods in steps, so the log shows the full
path to a failure. `StepLogger` uses SLF4J; add a binding (Logback, Log4j 2, `slf4j-simple`) to see output.

To report to another system, implement `StepProcessor`:

```kotlin
class AllureStepProcessor : StepProcessor {
    override fun doBeforeStep(stepTitle: String) { /* Allure.getLifecycle().startStep(...) */ }
    override fun doOnSuccess(stepTitle: String) { /* mark passed */ }
    override fun doOnFail(stepTitle: String, e: Throwable) { /* mark failed, attach a screenshot */ }
    override fun doAfterStep(stepTitle: String) { /* stopStep */ }
}
```

`StepWorker.processors` is a global list; register each processor once (the example guards this with
`StepsLogger.init()`).

## Ready-made steps

[`CommonSteps`](../remote-fixtures/src/main/kotlin/com/intellij/remoterobot/steps/CommonSteps.kt) in `remote-fixtures`:

| Method | What it does | Caveat |
|---|---|---|
| `invokeAction(actionId)` | `ActionManager.tryToExecute(action, ..., now = true)` posted with `invokeLater` | No project context, result ignored. Actions that open a popup (Search Everywhere, Find Action) may not show it. Write your own JS for those |
| `openProject(absolutePath)` | `ProjectManagerEx.openProject(path, OpenProjectTask)` via `invokeLater` | Returns before the project is open |
| `closeProject()` | `invokeAction("CloseProject")` | Returns before the project is closed |
| `waitForSmartMode(minutes)` | Polls `isDumbMode()` | Indexing only; other background tasks may still run |
| `isDumbMode()` | `DumbService.isDumb(project)` for the first `IdeFrameImpl` | `true` when no project is open |
| `wait(seconds)`, `waitMs(millis)` | `Thread.sleep` | Prefer `waitFor` |
| `executeCmd(cmd)` | Runs a process **on the IDE machine** and returns its output | Splits on spaces, no quoting |

## Keeping tests independent

With `runIdeForUiTests` one IDE serves the whole suite, so every test inherits the state the previous one left.

* Close projects in `@AfterEach`, then wait until no `IdeFrameImpl` is left, because `closeProject()` returns early.
* Close dialogs and popups a failed test left open (`Escape`, or find and close the dialog).
* Set IDE preferences once per run from JS instead of answering dialogs, for example:

  ```kotlin
  remoteRobot.runJs("""
      const settings = com.intellij.ide.GeneralSettings.getInstance()
      settings.setConfirmOpenNewProject(com.intellij.ide.GeneralSettings.OPEN_PROJECT_SAME_WINDOW)
      settings.setReopenLastProject(false)
  """, true)
  ```

* Work on a copy of the test project (the migration guide copies it into `build/`), so a failed run cannot dirty
  the checkout.
* For full isolation, start a fresh IDE per class with [ide-launcher](getting-started.md#launch-the-ide-from-the-test-with-ide-launcher).

## Collecting evidence on failure

The example's [`RemoteRobotExtension`](../ui-test-example/src/test/kotlin/org/intellij/examples/simple/plugin/utils/RemoteRobotExtension.kt)
implements `AfterTestExecutionCallback` and, when a test fails, writes to `build/reports/`:

* `hierarchy-<test>.html`: `GET /` saved to disk, plus `styles.css`. Opening it later shows the UI at the moment
  of failure;
* `<test>_<n>.png`: each `IdeFrameImpl` painted into an image through `callJs` (works without a visible screen).

Also useful:

* **IDE log:** `idea.log` in the sandbox. The directory layout depends on the Gradle plugin version and the task
  name; `find build/idea-sandbox -name idea.log` finds it.
* **Video:** the example uses `com.automation-remarks:video-recorder-junit5` with `@Video` on test methods and
  FFmpeg on CI. The migration guide records the Xvfb display with
  [`record-screen.sh`](../.github/scripts/record-screen.sh).

## Finding locators: the hierarchy page

Open `http://127.0.0.1:<port>/` (or `/hierarchy`) in a browser while the IDE runs. The page is the same XML model
XPath runs against, rendered as nested blocks:

* Each line shows the class and the text-like attributes. The browser's element inspector shows every attribute
  of the `<div>`, which are exactly the attributes XPath sees.
* The **eye** icon moves the IDE's mouse pointer to the component so you can see which one it is.
* The **locator** icon generates an XPath for the element and opens an editor under it. Typing in the editor
  evaluates your XPath against the page and shows what it matches.
* **Update page in 5 seconds** reloads the page after a countdown. Use the five seconds to open the menu, popup or
  dialog you want to inspect in the IDE.

The page is a snapshot of what is showing at load time. You can also save it: the example extension does this on
every failure.

## Recording steps with the test recorder

The robot-server plugin includes a recorder that turns clicks into Kotlin code.

1. In the test IDE, run **Find Action** (`Ctrl+Shift+A` / `Cmd+Shift+A`) → **Record UI Test**. A frame titled
   **UI Test Recorder** opens.
2. **Shift+click** (or Ctrl/Cmd+click) any component. A dialog shows the generated XPath and the operation (click,
   double click, right click, move). Confirm to add a step.
3. Or turn on **Record Mode** to record every click and typed text without dialogs.
4. Use **+** to add a hotkey, typing, or a `CommonSteps` call; edit or remove steps in the list.
5. **Use bundle keys in locators** makes locators language-independent but less stable.

The generated code appears in the frame and at `http://127.0.0.1:<port>/recorder`. Each mouse step looks like:

```kotlin
step("Click 'New Project'") {
     component("//div[@accessiblename='New Project' and @class='JButton']")
         .click()
}
```

The generated header imports `java.util.Duration`; change it to `java.time.Duration`. Treat the output as a
starting point: move locators into page objects and add waits.

## Using the library from Java

Everything works from Java, with a few naming rules from Kotlin interop:

```java
import static com.intellij.remoterobot.search.locators.Locators.byXpath;
import static com.intellij.remoterobot.stepsProcessing.StepWorkerKt.step;
import static com.intellij.remoterobot.utils.RepeatUtilsKt.waitFor;
import static com.intellij.remoterobot.utils.RepeatUtilsKt.waitForIgnoringError;
import static com.intellij.remoterobot.fixtures.dataExtractor.TextDataPredicatesKt.startsWith;

RemoteRobot remoteRobot = new RemoteRobot("http://127.0.0.1:8082");
waitForIgnoringError(Duration.ofMinutes(3), Duration.ofSeconds(5), "IDE to start", "IDE did not start",
        () -> remoteRobot.callJs("true"));

WelcomeFrame welcome = remoteRobot.find(WelcomeFrame.class, Duration.ofSeconds(10));  // uses @DefaultXpath
step("Open the wizard", () -> welcome.getNewProjectButton().click());
assert welcome.hasText(startsWith("IntelliJ IDEA"));

Keyboard keyboard = new Keyboard(remoteRobot);
keyboard.enterText("App");
```

* Kotlin properties become getters (`getNewProjectButton()`), `val text` becomes `getText()`.
* Top-level functions live in `<File>Kt` classes, except `Locators` (`@file:JvmName("Locators")`).
* Reified Kotlin overloads (`find<T>()`) are not callable from Java; use the `Class<T>` overloads.
* The lambda API (`execute { }`, `retrieve { }`, `byLambda`) does not work from Java at all.

Complete examples: [`CreateCommandLineJavaTest.java`](../ui-test-example/src/test/java/org/intellij/examples/simple/plugin/CreateCommandLineJavaTest.java),
[`WelcomeFrameFixture.java`](../ui-test-example/src/test/java/org/intellij/examples/simple/plugin/pages/WelcomeFrameFixture.java).
