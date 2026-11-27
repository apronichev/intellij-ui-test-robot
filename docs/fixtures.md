# Fixtures reference

Base classes live in `remote-robot` (`com.intellij.remoterobot.fixtures`); the ready-made fixtures and helpers live in
`remote-fixtures` (same package unless noted). Source:
[`remote-robot/.../fixtures`](../remote-robot/src/main/kotlin/com/intellij/remoterobot/fixtures),
[`remote-fixtures/.../fixtures`](../remote-fixtures/src/main/kotlin/com/intellij/remoterobot/fixtures).

Most fixtures are thin wrappers that run a line of JavaScript. When one does not do what you need, read its source,
copy the JS, and adjust it in your own fixture.

## Base classes (`remote-robot`)

### `Fixture` (abstract)

Constructor `(RemoteRobot, RemoteComponent)`. Exposes `remoteRobot` and `remoteComponent` (`id`, `className`, `name`,
`x`, `y`, `width`, `height` as of the lookup).

| Member | Description |
|---|---|
| `hasText(String)`, `hasText(Predicate<TextData>)`, `hasText((TextData) -> Boolean)` | Is the text painted on the component |
| `findText(String)`, `findText(Predicate<TextData>)` | First match as `RemoteText`; throws `NoSuchElementException` if none |
| `findAllText()`, `findAllText(String)`, `findAllText(Predicate)`, `findAllText(filter)` | All matches |
| `extractData(): List<TextData>`, `retrieveData(): ComponentData` | Raw painted text with positions and bundle keys |
| `getScreenshot(isPaintingMode = false)` | `BufferedImage` of the component |
| `runJs(script, runInEdt = false)`, `callJs<T>(script, runInEdt = false)` | [JavaScript](javascript.md) with `component` bound |
| `isShowing`, `hasFocus`, `isFocusOwner`, `locationOnScreen`, `componentHashCode` | Live properties, read on each access |
| `text(...)`, `allText(...)`, `execute { }`, `execute(script)`, `retrieve(script)` | Deprecated |

### `ComponentFixture : Fixture`

`click()`, `doubleClick()`, `rightClick()`, `rightDoubleClick()`, the same four with a `Point`, `moveMouse()`,
`moveMouse(Point)`, `getBackgroundColor()`, `getForegroundColor()`. All methods are `open`.

### `ContainerFixture : ComponentFixture, SearchContext`

`find(type, locator, timeout = 2s)`, `find(type, timeout)` (by `@DefaultXpath`), `findAll(type, locator)`,
`findAll(type)`, plus Kotlin reified versions. Searches are limited to the component's subtree.

### Annotations

* `@DefaultXpath(by: String, xpath: String)`: the locator used by `find(MyFixture::class.java)` without a locator.
* `@FixtureName(name: String)`: the name shown in step logs and lookup errors (default: simple class name).

### `RemoteText`

Returned by `findText`. Properties `text`, `point`. Methods `click(button = LEFT)`, `doubleClick(button = LEFT)`,
`rightClick()`, `moveMouse()`. Clicks happen at the recorded point, relative to the fixture's component.

### Text predicates (`com.intellij.remoterobot.fixtures.dataExtractor`)

`startsWith(s)`, `contains(s)`, `endsWith(s)`, `matches(regex)`, `byKey(bundleKey)`. Kotlin property delegates
`txt(text)`, `txt { filter }`, `allTxt(text)`, `allTxt { filter }`.

## Containers (`remote-fixtures`)

### `CommonContainerFixture : ContainerFixture`

The usual base for page objects. Every single-component method takes an optional timeout, default **5 s**.

| Method | Finds |
|---|---|
| `actionLink(locator)`, `actionLink(text)`, `actionLinks(locator)` | `ActionLinkFixture` |
| `button(locator)`, `button(text)`, `buttons(locator)` | `JButtonFixture` |
| `jLabel(locator)`, `jLabel(text)`, `jLabels(locator)` | `JLabelFixture` |
| `textField(locator)`, `textField(labelText, contains = true)`, `textFields(locator)` | `JTextFieldFixture`, by the label next to it |
| `textArea(locator = byType())`, `textAreas(locator)` | `JTextAreaFixture` |
| `comboBox(locator)`, `comboBox(labelText, contains = true)`, `comboBoxes(locator)` | `ComboBoxFixture` |
| `actionButton(locator = byType())`, `actionButtons(locator)` | `ActionButtonFixture` (toolbar buttons) |
| `checkBox(locator)`, `checkBox(text, contains = false)`, `checkBoxes(locator)` | `JCheckboxFixture` |
| `radioButton(locator)`, `radioButton(text)`, `radioButtons(locator)` | `JRadioButtonFixture` |
| `jList(locator) { }`, `jList { }`, `jLists(locator)` | `JListFixture` |
| `jTree(locator = byType()) { }`, `jTrees(locator)` | `JTreeFixture` |
| `jMenuBar { }`, `jMenuBar(locator) { }` | `JMenuBarFixture` |
| `jPopupMenu { }`, `jPopupMenu(locator) { }`, `jPopupMenus(locator)` | `JPopupMenuFixture` |
| `browser()`, `browser(locator)` | `JCefBrowserFixture` (picks a macOS or canvas locator by OS) |
| `textEditor()`, `textEditor(locator)`, `textEditors(locator)` | `TextEditorFixture` |
| `heavyWeightWindow()`, `heavyWeightWindow(locator)`, `heavyWeightWindows(locator)` | `HeavyWeightWindowFixture` (popups) |

Methods that take a `text` match `@visible_text` exactly (the painted text), not the `text` field.

### `HeavyWeightWindowFixture : CommonContainerFixture`

Popups shown in their own window. `byXpath` locator `//div[@class='HeavyWeightWindow']`; `itemsList` returns the
`MyList` inside as `JListFixture`.

### `JMenuBarFixture : CommonContainerFixture`

`select(vararg items)`: opens the menu and walks to the item, for example `select("File", "New", "Project...")`.
When the macOS screen menu bar is enabled (`apple.laf.useScreenMenuBar` or `jbScreenMenuBar.enabled`), it drives the
native menu through `osascript` instead; it recognises the main JetBrains IDEs by product name. Locator `byType()`.

## Widgets

| Fixture | Locators | Members |
|---|---|---|
| `ActionButtonFixture` | `byType()`, `byTooltipText(t)`, `byTooltipTextContains(t)`; default `//div[@class='ActionButton']` | `tooltipText`, `templatePresentationText`, `isEnabled()`, `popState()` → `NORMAL`, `POPPED`, `PUSHED`, `SELECTED` |
| `ActionLinkFixture` | `byText(t)`, `byTextContains(t)` | inherits `ComponentFixture` |
| `JButtonFixture` | `byText(t)`, `byFixedSizeButtonType()`, `byMainButtonType(t)` (the main part of an option button) | `text`, `icon`, `isEnabled()`, `clickWhenEnabled()` (waits up to 5 s) |
| `JCheckboxFixture` | `byText(t)`, `byTextContains(t)` | `text`, `isSelected()`, `select()`, `unselect()`, `setValue(Boolean)` (click only when the state differs) |
| `JRadioButtonFixture` | `byText(t)` | `text`, `isSelected()`, `select()`, `unselect()`, `setValue(Boolean)` |
| `JLabelFixture` | `byText(t)`, `byContainsText(t)`, `byLinkLabelText(t)` | `value`, `isVisible()` |
| `JTextFieldFixture` | `byType()`, `byLabel(jLabelFixture)` | `text` (get and set), `isEnabled` |
| `JTextAreaFixture` | `byType()`, `byLabel(jLabelFixture)` | `text` (read only) |
| `ComboBoxFixture` | `byType()`, `byLabel(jLabelFixture)` | `selectItem(text)`, `selectItemContains(text)`, `selectedText()`, `listValues()` |
| `JListFixture` (container) | `byType()`, `byItem(text)` | `collectItems()`, `collectSelectedItems()`, `clickItem(text, fullMatch = true)`, `clickItemAtIndex(i)`, `setCellReaderWidth(px)` |
| `JTableFixture` | `byType()` | `rowCount`, `columnCount`, `collectItems(): List<List<String>>`, `selectedItem()`, `clickCell(r, c)`, `rightClickCell`, `doubleClickCell` |
| `JPopupMenuFixture` (container) | `byType()`, `byContainsItem(text)` | `select(vararg items)` through submenus, `collectItems()`, `jMenu(text)`, `menuItem(text)` (by accessible name) |
| `JTreeFixture` | `byType()` | see below |

Notes:

* `byLabel(...)` uses the label's `labelFor` when it is set, otherwise the nearest matching component to the right
  of the label. It is built on the deprecated lambda API.
* `JTextFieldFixture.text = ...` escapes backslashes but not single quotes; a value containing `'` breaks the script.
* `JListFixture`, `JTreeFixture`, `JTableFixture` and `ComboBoxFixture` set up an AssertJ Swing fixture and a cell
  reader on the server in their `init`. Cell text is read by painting the renderer, so it is what the user sees. If
  list text is cut off, increase `setCellReaderWidth`.

### `JTreeFixture`

Paths are lists of row labels from the root, as painted. `fullMatch = false` matches labels that contain the given text.

| Member | Description |
|---|---|
| `clickPath(vararg path, fullMatch)`, `doubleClickPath`, `rightClickPath` | Click a visible (expanded) path; throws `PathNotFoundException` |
| `clickRowWithText(text, fullMatch)`, `doubleClickRowWithText`, `rightClickRowWithText` | Click a row by its label |
| `clickRow(n)`, `doubleClickRow(n)`, `rightClickRow(n)` | Click a row by index |
| `collectRows(): List<String>`, `collectExpandedPaths()`, `collectSelectedPaths()`, `getValueAtRow(n)` | Read the tree |
| `isPathExists(vararg path, fullMatch)`, `isPathSelected(vararg path)` | Checks without expanding |
| `expand(vararg path)` | Expands with `TreeUtil.promiseExpand`, comparing each node's `toString()` exactly (which can differ from the painted label); blocks up to the expand timeout |
| `expandAll()`, `expandAllExcept(vararg nodes)`, `collapsePath(vararg path, fullMatch)` | Bulk changes |
| `setExpandTimeout(ms)` | Default 5000 ms |

Project View root nodes often read as `name ~/path`; use `fullMatch = false` or the exact label.

## Editor

### `TextEditorFixture : ContainerFixture`

Locator `//div[@class='PsiAwareTextEditorComponent']`. Properties `editor: EditorFixture`, `gutter: GutterFixture`,
`statusButton` (the inspection widget).

### `EditorFixture : ContainerFixture`

Locator `//div[@class='EditorComponentImpl']`.

| Member | Description |
|---|---|
| `text` | Get: the document text. Set: replaces the document in a write command |
| `selectedText`, `caretOffset`, `fileName`, `filePath` | Read state |
| `clickOnOffset(offset, button = LEFT, times = 1)` | Click at a document offset |
| `scrollToOffset(offset)` | Scroll so the offset is visible |
| `insertTextAtLine(line, offset, value)` | Click there and insert text |
| `replaceText(old, new)`, `selectText(text)` | Operate on the first occurrence |

The setter and the text-changing methods splice the value into a JavaScript string literal without escaping. Text
with double quotes, backslashes or line breaks breaks the script; for such content, use the clipboard and the
`EditorPaste` action (see `pasteUi` in
[`DebugFirstJavaAppTest.kt`](../ui-test-example/src/test/kotlin/org/intellij/examples/simple/plugin/DebugFirstJavaAppTest.kt))
or your own `runJs` with JSON-encoded text.

### `GutterFixture`

Locator `//div[@class='EditorGutterComponentImpl']`. `getIcons(): List<GutterIcon>`, each with `lineNumber`
(1-based), `description` (the icon's `toString()`, for example containing `run.svg`), `point`, and `click()`,
`rightClick()`, `moveMouse()`.

## Embedded browser

### `JCefBrowserFixture`

Wraps a JCEF browser component. `canvasLocator` and `macLocator` are the default locators;
`CommonContainerFixture.browser()` picks one by OS. On creation it finds the `JBCefBrowser` and installs a
`JBCefJSQuery` bridge.

| Member | Description |
|---|---|
| `findElement(xpath, wait = 5s): DomElement`, `findElements(xpath)`, `exist(xpath)` | XPath over the page DOM |
| `findElementByText(t)`, `findElementsByText(t)`, `findElementByContainsText(t)`, `findElementsByContainsText(t)` | By text |
| `scrollTo(xpath)`, `getDom()` | Page helpers |
| `executeJsInBrowser(js): String` | Runs JS in the page and returns its result as a string, 3 s timeout |

`DomElement` has `html`, `click()`, `clickAtCenter()`, `scroll()`. Script failures throw `JCEFScriptExecutionError`.

## Helpers

| Helper | Package | Description |
|---|---|---|
| `Keyboard`, `RemoteRobot.keyboard { }`, `Fixture.keyboard { }` | `com.intellij.remoterobot.utils` | `key`, `hotKey`, `enter`, `escape`, `up`, `down`, `backspace`, `enterText`, `pressing`, `selectAll`, `doubleKeyPress` |
| `Locators` | `com.intellij.remoterobot.utils` | XPath builders by type and properties |
| `RelativeLocators.byLabel<T>(label)`, `byComponentNearby<T>(fixture, Direction.RIGHT/UNDER)` | `com.intellij.remoterobot.utils` | Find a component by its position relative to another (lambda locators, Kotlin only) |
| `hasSingleComponent(locator)`, `hasAnyComponent(locator)` | `com.intellij.remoterobot.utils` | On `RemoteRobot` and `ContainerFixture`, no wait |
| `getIdeBuildNumber()`, `getSystemProperty(name)` | `com.intellij.remoterobot.utils` | On `RemoteRobot` |
| `component(locator, timeout = 5s)`, `components(locator)` | `com.intellij.remoterobot.fixtures` | Find plain `ComponentFixture`s |
| `CommonSteps` | `com.intellij.remoterobot.steps` | See [Writing tests](writing-tests.md#ready-made-steps) |

`@Step` and `@StepParameter` on `CommonSteps` methods are metadata for the test recorder.

## Writing your own fixture

```kotlin
@FixtureName("Run tool window")
@DefaultXpath("by id", "//div[@class='InternalDecoratorImpl' and @accessiblename='Run']")
class RunToolWindow(remoteRobot: RemoteRobot, remoteComponent: RemoteComponent) :
    CommonContainerFixture(remoteRobot, remoteComponent) {

    val consoleText: String
        get() = callJs("""
            const consoles = new ArrayList()
            // find ConsoleViewImpl under this component and read its text
            const queue = [component]
            while (queue.length > 0) {
                const c = queue.shift()
                if (c.getClass().getSimpleName() == 'ConsoleViewImpl') consoles.add(String(c.getText()))
                if (c.getComponents) for (const child of c.getComponents()) queue.push(child)
            }
            consoles.isEmpty() ? '' : consoles.get(0)
        """, true)

    fun stop() = actionButton(ActionButtonFixture.byTooltipText("Stop")).click()
}
```

Rules:

1. Public class, public `(RemoteRobot, RemoteComponent)` constructor.
2. Extend `ContainerFixture` (or `CommonContainerFixture`) if it has children you want to find.
3. Children as getters, so they are looked up when used.
4. Wrap user-visible operations in `step("...") { }` so logs read like a scenario.
5. Do slow setup once in `init` with `runJs` and keep handles in `local`.
6. Encode values you put into scripts (see [Passing values into scripts](javascript.md#passing-values-into-scripts)).

To contribute a fixture to `remote-fixtures`, see [Development](development.md#adding-a-fixture-to-remote-fixtures).
