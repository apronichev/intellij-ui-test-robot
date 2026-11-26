package org.intellij.examples.simple.plugin

import com.google.gson.Gson
import com.intellij.remoterobot.RemoteRobot
import com.intellij.remoterobot.fixtures.ComponentFixture
import com.intellij.remoterobot.fixtures.JTreeFixture
import com.intellij.remoterobot.fixtures.TextEditorFixture
import com.intellij.remoterobot.search.locators.byXpath
import com.intellij.remoterobot.utils.waitForIgnoringError
import org.intellij.examples.simple.plugin.pages.IdeaFrame
import org.intellij.examples.simple.plugin.pages.DialogFixture
import org.intellij.examples.simple.plugin.utils.RemoteRobotExtension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.awt.Point
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** The debugging workflow in https://www.jetbrains.com/help/idea/debugging-your-first-java-application.html. */
@ExtendWith(RemoteRobotExtension::class)
class DebugFirstJavaAppTest {
    @Test
    fun findsAndFixesTheAverageBug(remoteRobot: RemoteRobot, @TempDir tempDir: Path) {
        val projectDir = tempDir.resolve("AverageFinder")
        val projectPath = projectDir.toAbsolutePath().toString()
        val jdkHome = Path.of(checkNotNull(System.getenv("JAVA_HOME")) { "JAVA_HOME must point to JDK 25" })
        check(Files.readString(jdkHome.resolve("release")).contains("JAVA_VERSION=\"25")) {
            "The tutorial needs JDK 25; JAVA_HOME points to $jdkHome"
        }

        waitForIgnoringError(Duration.ofMinutes(5)) { remoteRobot.callJs<Boolean>("true") }
        val build: String = remoteRobot.callJs(
            "com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild().asString()"
        )
        assertTrue(build.startsWith("IU-263."), "Expected IDEA 2026.3, got $build")
        val previousSettings: String = remoteRobot.callJs(
            """
                const settings = com.intellij.ide.GeneralSettings.getInstance()
                settings.getConfirmOpenNewProject() + ':' + settings.isReopenLastProject()
            """.trimIndent(), true
        )
        remoteRobot.runJs(
            """
                const settings = com.intellij.ide.GeneralSettings.getInstance()
                settings.setConfirmOpenNewProject(com.intellij.ide.GeneralSettings.OPEN_PROJECT_SAME_WINDOW)
                settings.setReopenLastProject(false)
                com.intellij.ide.impl.TrustedPaths.getInstance().setProjectPathTrusted(
                    java.nio.file.Paths.get(${js(projectPath)}), true)
            """.trimIndent(), true
        )

        try {
            createProjectInWizard(remoteRobot, tempDir, jdkHome)
            waitForIgnoringError(Duration.ofMinutes(5), description = "wizard-created AverageFinder project to open") {
                remoteRobot.findAll<IdeaFrame>().any { frame -> frame.run {
                    callJs<Boolean>("String(component.getProject().getBasePath()) == ${js(projectPath)}") &&
                        !isDumbMode() &&
                        callJs<Int>("com.intellij.openapi.module.ModuleManager.getInstance(component.getProject()).getModules().length") > 0
                } }
            }
            val frame = remoteRobot.findAll<IdeaFrame>().first {
                it.callJs<Boolean>("String(component.getProject().getBasePath()) == ${js(projectPath)}")
            }
            val selectedJdkHome = frame.callJs<String>(
                """
                    const sdk = com.intellij.openapi.roots.ProjectRootManager.getInstance(component.getProject()).getProjectSdk()
                    String(sdk.getHomePath())
                """.trimIndent()
            )
            assertEquals(jdkHome.toRealPath(), Path.of(selectedJdkHome).toRealPath())
            assertTrue(Files.isRegularFile(projectDir.resolve("pom.xml")), "Maven build file should be generated")
            assertTrue(Files.isRegularFile(projectDir.resolve("src/main/java/org/example/Main.java")), "Sample Java file should be generated")
            openMainFromProjectView(frame)
            val textEditor = frame.find(TextEditorFixture::class.java, TextEditorFixture.locator, Duration.ofMinutes(2))
            val editor = textEditor.editor
            assertTrue(editor.filePath.endsWith("/src/main/java/org/example/Main.java"))
            replaceEditorWithTutorialCode(editor)
            assertTrue(editor.text.contains("return result;"))
            assertEquals("Main.java", editor.fileName)

            // Invoke the same Run action as the topic's Shift+F10 shortcut.
            waitForIgnoringError(Duration.ofMinutes(1), description = "Run icon beside the tutorial main method") {
                textEditor.gutter.getIcons().any { it.description.contains("run.svg") }
            }
            editorAction(editor, "Run")
            val firstRunDialogLocator = byXpath("//div[@class='MyDialog' and starts-with(@title,'Create Run Configuration:')]")
            waitForIgnoringError(Duration.ofMinutes(2), description = "Run action to start or request a configuration") {
                remoteRobot.findAll<DialogFixture>(firstRunDialogLocator).isNotEmpty() ||
                    consoleText(frame).contains("The average is 0.0")
            }
            // A fresh 2026.3 project can open this dialog on the first Run; the topic omits it.
            remoteRobot.findAll<DialogFixture>(firstRunDialogLocator).firstOrNull()?.let { dialog ->
                assertEquals("", dialog.find<ComponentFixture>(
                    byXpath("//div[@class='ExpandableTextField' and @accessiblename='Program arguments']")
                ).callJs<String>("component.getText()", true))
                clickUi(dialog.find(byXpath("//div[@class='JButton' and @text='OK']")))
            }
            waitForIgnoringError(Duration.ofMinutes(2), description = "initial run without arguments") {
                consoleText(frame).contains("The average is 0.0")
            }
            val callLine = editor.text.substringBefore("double avg = findAverage(args);").count { it == '\n' }
            clickGutterAtLine(textEditor, callLine)
            waitForIgnoringError(Duration.ofSeconds(10), description = "breakpoint at findAverage call") {
                hasBreakpoint(frame, callLine)
            }
            waitForIgnoringError(Duration.ofSeconds(10), description = "breakpoint icon in the gutter") {
                textEditor.gutter.getIcons().any { it.lineNumber == callLine + 1 && "breakpoint" in it.description }
            }
            configureArgumentsFromGutter(remoteRobot, textEditor)
            runFromGutter(remoteRobot, textEditor, "Run")
            waitForIgnoringError(Duration.ofMinutes(2), description = "faulty output 6.0") {
                consoleText(frame).contains("The average is 6.0")
            }
            runFromGutter(remoteRobot, textEditor, "Debug")
            waitForIgnoringError(Duration.ofMinutes(2), description = "debugger to stop at the call") {
                frame.callJs<Boolean>(
                    """
                        const session = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject()).getCurrentSession()
                        session != null && session.isSuspended() &&
                            session.getCurrentPosition() != null && session.getCurrentPosition().getLine() == $callLine
                    """.trimIndent()
                )
            }
            assertTrue(frame.callJs<Boolean>(
                """
                    com.intellij.openapi.wm.ToolWindowManager.getInstance(component.getProject())
                        .getToolWindow("Debug").isVisible()
                """.trimIndent(), true
            ), "The Debug tool window should be visible at the breakpoint")
            assertTrue(frame.findAll<ComponentFixture>(byXpath("//div[@accessiblename='Step Into']")).isNotEmpty())
            assertTrue(frame.findAll<ComponentFixture>(byXpath("//div[contains(@accessiblename,'Threads') and contains(@accessiblename,'Variables')]")).isNotEmpty())
            waitForIgnoringError(Duration.ofSeconds(10), description = "args in the Variables panel") {
                frame.findAll<ComponentFixture>(byXpath("//div[@class='XDebuggerTree' and contains(@visible_text,'args')]")).isNotEmpty()
            }
            assertEquals("1|2|3", readArguments(frame, "args"))
            val stepTrace = mutableListOf<String>()
            var foundThirdInput = false
            for (stepNumber in 1..12) {
                stepInto(frame)
                val location = sourceLocation(frame)
                val s = readLocal(frame, "s")
                val result = readLocal(frame, "result")
                stepTrace += "$stepNumber: $location, s=$s, result=$result"
                if (s == "3" && result == "3.0") {
                    foundThirdInput = true
                    break
                }
            }
            assertTrue(foundThirdInput, "Expected s=3 and result=3.0; trace: $stepTrace")
            assertEquals("Main.java:10", sourceLocation(frame))
            stepInto(frame)
            stepInto(frame)
            assertEquals("Main.java:12", sourceLocation(frame))
            assertEquals("6.0", readLocal(frame, "result"))

            replaceReturnStatementInEditor(editor)
            waitForIgnoringError(Duration.ofSeconds(20), description = "corrected return statement pasted into Main.java") {
                editor.text.contains("return result / input.length;")
            }
            clickUi(frame.findAll<ComponentFixture>(byXpath("//div[@class='ActionButton' and starts-with(@accessiblename,'Stop ')]")).last())
            waitForIgnoringError(Duration.ofSeconds(30), description = "debugger to stop") {
                frame.callJs<Boolean>(
                    """
                        const sessions = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject()).getDebugSessions()
                        let running = false
                        for (let i = 0; i < sessions.length; i++) if (!sessions[i].isStopped()) running = true
                        !running
                    """.trimIndent()
                )
            }
            runFromGutter(remoteRobot, textEditor, "Run")
            waitForIgnoringError(Duration.ofMinutes(2), description = "corrected output 2.0") {
                consoleText(frame).contains("The average is 2.0")
            }
            val finalOutput = consoleText(frame)
            assertTrue(finalOutput.contains("The average is 2.0"), finalOutput)
            assertTrue(!finalOutput.contains("The average is 6.0"), finalOutput)

        } finally {
            remoteRobot.findAll<DialogFixture>(
                byXpath("//div[@class='MyDialog' and contains(@title,'Run Configuration:')]")
            ).forEach { dialog ->
                dialog.findAll<ComponentFixture>(byXpath("//div[@class='JButton' and @text='Cancel']"))
                    .firstOrNull()?.let { clickUi(it) }
            }
            remoteRobot.runJs(
                """
                    const targetPath = ${js(projectPath)}
                    const projects = com.intellij.openapi.project.ProjectManager.getInstance().getOpenProjects()
                    for (let i = 0; i < projects.length; i++) {
                        if (String(projects[i].getBasePath()) == targetPath) {
                            const project = projects[i]
                            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(
                                new Runnable({run: function() {
                                    const session = com.intellij.xdebugger.XDebuggerManager.getInstance(project).getCurrentSession()
                                    if (session && !session.isStopped()) session.stop()
                                    com.intellij.openapi.project.ex.ProjectManagerEx.getInstanceEx().forceCloseProject(project)
                                }})
                            )
                        }
                    }
                """.trimIndent()
            )
            waitForIgnoringError(Duration.ofSeconds(60), description = "AverageFinder to close") {
                remoteRobot.callJs<Boolean>(
                    """
                        const targetPath = ${js(projectPath)}
                        const projects = com.intellij.openapi.project.ProjectManager.getInstance().getOpenProjects()
                        let stillOpen = false
                        for (let i = 0; i < projects.length; i++) {
                            if (String(projects[i].getBasePath()) == targetPath) stillOpen = true
                        }
                        !stillOpen
                    """.trimIndent()
                )
            }
            remoteRobot.runJs(
                """
                    const settings = com.intellij.ide.GeneralSettings.getInstance()
                    settings.setConfirmOpenNewProject(${previousSettings.substringBefore(':')})
                    settings.setReopenLastProject(${previousSettings.substringAfter(':')})
                """.trimIndent(), true
            )
        }
    }

    private fun createProjectInWizard(remoteRobot: RemoteRobot, parent: Path, jdkHome: Path) {
        // IDEA 2026.3's Home screen exposes New > Project as a popup list.
        clickUi(remoteRobot.find(byXpath("//div[@class='DisclosureButton' and @accessiblename='New']")))
        val newList = remoteRobot.find<ComponentFixture>(
            byXpath("//div[@class='MyList' and contains(@visible_text,'Project')]") , Duration.ofSeconds(20)
        )
        assertTrue(newList.callJs<String>("String(component.getModel().getElementAt(0))").contains("Project"))
        clickListRow(newList, 0)
        val dialog = remoteRobot.find<DialogFixture>(DialogFixture.byTitle("New Project"), Duration.ofSeconds(30))
        val languages = dialog.find<ComponentFixture>(byXpath("//div[@class='JBList' and @accessiblename='Project types']"))
        clickListRow(languages, 0)
        waitForIgnoringError(Duration.ofSeconds(10), description = "Java selected in New Project dialog") {
            languages.callJs<Int>("component.getSelectedIndex()", true) == 0
        }
        typeUi(dialog.find(byXpath("//div[@class='JBTextField' and @accessiblename='Name:']")), "AverageFinder")
        typeUi(dialog.find(byXpath("//div[@class='ExtendableTextField' and @accessiblename='Location:']")), parent.toAbsolutePath().toString())
        clickUi(dialog.find(byXpath("//div[@class='SegmentedButton' and @accessiblename='Maven']")))

        val jdkCombo = dialog.find<ComponentFixture>(byXpath("//div[@class='ProjectWizardJdkComboBox' and @accessiblename='JDK:']"))
        clickUi(jdkCombo)
        val jdkList = remoteRobot.find<ComponentFixture>(
            byXpath("//div[@class='MyList' and contains(@visible_text,'JDK') or @class='MyList' and contains(@visible_text,'Temurin')]") ,
            Duration.ofSeconds(20)
        )
        val choices = jdkList.callJs<ArrayList<String>>(
            """
                const values = new java.util.ArrayList()
                for (let i=0; i<component.getModel().getSize(); i++) values.add(String(component.getModel().getElementAt(i)))
                values
            """.trimIndent()
        )
        val jdkPath = jdkHome.toRealPath().toString()
        val jdkIndex = choices.indexOfFirst { it.contains(jdkPath) || it.contains(jdkHome.toString()) }
        check(jdkIndex >= 0) { "JDK 25 is absent from the JDK chooser: $choices" }
        val currentJdkCombo = dialog.find<ComponentFixture>(
            byXpath("//div[@class='ProjectWizardJdkComboBox' and @accessiblename='JDK:']")
        )
        // AssertJ's combo driver and posted list/key events do not select this IDE popup on macOS.
        // Keep the installed JDK 25 if already selected; otherwise select the verified wizard item.
        if (currentJdkCombo.callJs<Int>("component.getSelectedIndex()", true) != jdkIndex) {
            currentJdkCombo.runJs("component.setSelectedIndex($jdkIndex)", true)
        }
        currentJdkCombo.runJs("component.hidePopup()", true)
        waitForIgnoringError(Duration.ofSeconds(10), description = "JDK 25 selected in New Project dialog") {
            dialog.find<ComponentFixture>(byXpath("//div[@class='ProjectWizardJdkComboBox' and @accessiblename='JDK:']"))
                .callJs<Int>("component.getSelectedIndex()", true) == jdkIndex
        }

        val sample = dialog.find<ComponentFixture>(byXpath("//div[@class='JBCheckBox' and @text='Add sample code']"))
        if (!sample.callJs<Boolean>("component.isSelected()", true)) clickUi(sample)
        assertTrue(sample.callJs<Boolean>("component.isSelected()", true), "Add sample code should be selected")
        clickUi(dialog.find(byXpath("//div[@class='JButton' and @text='Create']")))
    }

    private fun openMainFromProjectView(frame: IdeaFrame) {
        val tree = frame.find<JTreeFixture>(
            byXpath("//div[@class='MyProjectViewTree' and @accessiblename='Project structure tree']"),
            Duration.ofSeconds(30)
        )
        fun rows() = tree.collectRows()
        waitForIgnoringError(Duration.ofMinutes(2), description = "AverageFinder in Project tree") {
            rows().any { it.startsWith(frame.projectName) }
        }
        fun expandFor(child: String, parent: String) {
            if (rows().none { it.equals(child, ignoreCase = true) }) {
                val index = rows().indexOfFirst { it.equals(parent, ignoreCase = true) || it.startsWith("$parent ") }
                check(index >= 0) { "Cannot find $parent in Project tree: ${rows()}" }
                clickTreeRow(tree, index, 2)
                waitForIgnoringError(Duration.ofSeconds(20), description = "$child in Project tree") {
                    rows().any { it.equals(child, ignoreCase = true) }
                }
            }
        }
        expandFor("src", frame.projectName)
        expandFor("main", "src")
        expandFor("java", "main")
        fun hasMain() = rows().any { it == "Main" || it == "Main.java" }
        if (!hasMain() && rows().none { it == "org.example" || it == "org" }) {
            clickTreeRow(tree, rows().indexOfFirst { it == "java" }, 2)
            waitForIgnoringError(Duration.ofSeconds(20), description = "Java package in Project tree") {
                rows().any { it == "org.example" || it == "org" } || hasMain()
            }
        }
        if (!hasMain()) {
            val packageNode = if (rows().contains("org.example")) "org.example" else "org"
            clickTreeRow(tree, rows().indexOf(packageNode), 2)
            waitForIgnoringError(Duration.ofSeconds(20), description = "Main class in Project tree") {
                hasMain() || rows().any { it == "example" }
            }
        }
        if (!hasMain() && rows().contains("example")) {
            clickTreeRow(tree, rows().indexOf("example"), 2)
        }
        val mainRow = rows().indexOfFirst { it == "Main" || it == "Main.java" }
        check(mainRow >= 0) { "Main class is absent from Project tree: ${rows()}" }
        for (attempt in 1..3) {
            clickTreeRow(tree, mainRow, 2)
            val opened = runCatching {
                waitForIgnoringError(Duration.ofSeconds(8), description = "Main.java editor") {
                    frame.findAll<TextEditorFixture>(TextEditorFixture.locator).any { it.editor.fileName == "Main.java" }
                }
            }.isSuccess
            if (opened) return
        }
        error("Double-clicking Main in Project view did not open Main.java")
    }

    private fun replaceEditorWithTutorialCode(editor: ComponentFixture) {
        val source = javaClass.getResourceAsStream("/debug-first-java-app/Main.java")
            .use { checkNotNull(it) { "Missing tutorial Java source" }.bufferedReader().readText() }
        clickUi(editor)
        editorAction(editor, "${'$'}SelectAll")
        waitForIgnoringError(Duration.ofSeconds(10), description = "sample code selected in Main.java") {
            editor.callJs<String>("String(component.getEditor().getSelectionModel().getSelectedText())", true) != "null"
        }
        pasteUi(editor, source)
        waitForIgnoringError(Duration.ofSeconds(20), description = "tutorial code pasted into Main.java") {
            editor.callJs<String>("component.getEditor().getDocument().getText()", true).trim() == source.trim()
        }
    }

    private fun replaceReturnStatementInEditor(editor: ComponentFixture) {
        val text = editor.callJs<String>("component.getEditor().getDocument().getText()", true)
        val start = text.indexOf("return result;")
        check(start >= 0) { "Cannot find return result; in Main.java" }
        val end = start + "return result;".length
        editor.runJs(
            """
                const e = component.getEditor()
                e.getScrollingModel().scrollTo(e.offsetToLogicalPosition($start), com.intellij.openapi.editor.ScrollType.CENTER)
            """.trimIndent(), true
        )
        editor.runJs(
            """
                const e = component.getEditor()
                const a = e.visualPositionToXY(e.offsetToVisualPosition($start))
                const b = e.visualPositionToXY(e.offsetToVisualPosition($end))
                const queue = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue()
                const event = java.awt.event.MouseEvent
                const now = java.lang.System.currentTimeMillis()
                const y = a.y + e.getLineHeight()/2
                queue.postEvent(new event(component, event.MOUSE_PRESSED, now,
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK, a.x, y, 1, false, event.BUTTON1))
                queue.postEvent(new event(component, event.MOUSE_DRAGGED, now+1,
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK, b.x, y, 1, false, event.BUTTON1))
                queue.postEvent(new event(component, event.MOUSE_RELEASED, now+2,
                    0, b.x, y, 1, false, event.BUTTON1))
            """.trimIndent(), true
        )
        waitForIgnoringError(Duration.ofSeconds(10), description = "return statement selected in editor") {
            editor.callJs<String>("String(component.getEditor().getSelectionModel().getSelectedText())", true) == "return result;"
        }
        pasteUi(editor, "return result / input.length;")
    }

    private fun runFromGutter(remoteRobot: RemoteRobot, textEditor: TextEditorFixture, action: String) {
        textEditor.editor.runJs(
            "component.getEditor().getScrollingModel().scrollTo(component.getEditor().offsetToLogicalPosition(0), com.intellij.openapi.editor.ScrollType.CENTER)",
            true
        )
        waitForIgnoringError(Duration.ofMinutes(1), description = "Run icon beside the tutorial main method") {
            textEditor.gutter.getIcons().any { it.description.contains("run.svg") }
        }
        val icon = textEditor.gutter.getIcons().firstOrNull { it.description.contains("run.svg") }
            ?: error("The main method's Run gutter icon is missing: ${textEditor.gutter.getIcons()}")
        clickUi(textEditor.gutter, icon.point)
        val popup = remoteRobot.find<ComponentFixture>(
            byXpath("//div[@class='ActionMenuItem' and starts-with(@text,'$action ') and @defaulticon='${if (action == "Run") "run.svg" else "debug.svg"}']"),
            Duration.ofSeconds(20)
        )
        clickUi(popup)
    }

    private fun configureArgumentsFromGutter(remoteRobot: RemoteRobot, textEditor: TextEditorFixture) {
        val icon = textEditor.gutter.getIcons().firstOrNull { it.description.contains("run.svg") }
            ?: error("The main method's Run gutter icon is missing")
        clickUi(textEditor.gutter, icon.point)
        clickUi(remoteRobot.find(
            byXpath("//div[@class='ActionMenuItem' and starts-with(@text,'Modify Run Configuration')]") ,
            Duration.ofSeconds(20)
        ))
        val dialog = remoteRobot.find<DialogFixture>(
            byXpath("//div[@class='MyDialog' and (starts-with(@title,'Edit Run Configuration:') or starts-with(@title,'Create Run Configuration:'))]") ,
            Duration.ofSeconds(30)
        )
        val programArgs = dialog.find<ComponentFixture>(byXpath("//div[@class='ExpandableTextField' and @accessiblename='Program arguments']"))
        typeUi(programArgs, "1 2 3")
        assertEquals("1 2 3", programArgs.callJs<String>("component.getText()", true))
        clickUi(dialog.find(byXpath("//div[@class='JButton' and @text='Apply']")))
        clickUi(dialog.find(byXpath("//div[@class='JButton' and @text='OK']")))
    }

    /** Post real Swing mouse events to the target control; macOS desktop Robot clicks can hit another IDEA window. */
    private fun clickUi(target: ComponentFixture, point: Point? = null, count: Int = 1) {
        target.runJs(
            """
                const event = java.awt.event.MouseEvent
                const queue = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue()
                const x = ${point?.x ?: -1} < 0 ? component.getWidth()/2 : ${point?.x ?: -1}
                const y = ${point?.y ?: -1} < 0 ? component.getHeight()/2 : ${point?.y ?: -1}
                const now = java.lang.System.currentTimeMillis()
                for (let i=1; i<=$count; i++) {
                    queue.postEvent(new event(component, event.MOUSE_PRESSED, now+i*50,
                        java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x, y, i, false, event.BUTTON1))
                    queue.postEvent(new event(component, event.MOUSE_RELEASED, now+i*50+1,
                        0, x, y, i, false, event.BUTTON1))
                    queue.postEvent(new event(component, event.MOUSE_CLICKED, now+i*50+2,
                        0, x, y, i, false, event.BUTTON1))
                }
            """.trimIndent()
        )
    }

    private fun clickListRow(list: ComponentFixture, index: Int) {
        val point: Point = list.callJs(
            """
                component.ensureIndexIsVisible($index)
                const bounds = component.getCellBounds($index, $index)
                new java.awt.Point(bounds.x + bounds.width/2, bounds.y + bounds.height/2)
            """.trimIndent(), true
        )
        clickUi(list, point)
    }

    private fun clickTreeRow(tree: JTreeFixture, index: Int, count: Int) {
        val point: Point = tree.callJs(
            """
                component.scrollRowToVisible($index)
                const bounds = component.getRowBounds($index)
                new java.awt.Point(bounds.x + bounds.width/2, bounds.y + bounds.height/2)
            """.trimIndent(), true
        )
        clickUi(tree, point, count)
    }

    private fun typeUi(target: ComponentFixture, value: String, selectAll: Boolean = true) {
        target.runJs(
            """
                if ($selectAll) component.selectAll()
                const event = java.awt.event.KeyEvent
                const value = ${js(value)}
                for (let i=0; i<value.length; i++) {
                    component.dispatchEvent(new event(component, event.KEY_TYPED,
                        java.lang.System.currentTimeMillis(), 0, event.VK_UNDEFINED, value.charAt(i)))
                }
            """.trimIndent(), true
        )
    }

    private fun editorAction(target: ComponentFixture, actionId: String) {
        target.runJs(
            """
                const action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction(${js(actionId)})
                if (!action) throw new Error('Editor action is unavailable: ' + ${js(actionId)})
                const context = com.intellij.ide.DataManager.getInstance().getDataContext(component)
                const event = com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    action, null, com.intellij.openapi.actionSystem.ActionPlaces.UNKNOWN, context)
                com.intellij.openapi.actionSystem.ex.ActionUtil.performActionDumbAwareWithCallbacks(action, event)
            """.trimIndent(), true
        )
    }

    private fun pasteUi(target: ComponentFixture, value: String) {
        target.runJs(
            """
                const text = new java.awt.datatransfer.StringSelection(${js(value)})
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(text, text)
            """.trimIndent()
        )
        target.runJs(
            """
                const targetComponent = component
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(
                    new java.lang.Runnable({run: function() {
                        const action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction('EditorPaste')
                        const context = com.intellij.ide.DataManager.getInstance().getDataContext(targetComponent)
                        const event = com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                            action, null, com.intellij.openapi.actionSystem.ActionPlaces.UNKNOWN, context)
                        com.intellij.openapi.actionSystem.ex.ActionUtil.performActionDumbAwareWithCallbacks(action, event)
                    }}), com.intellij.openapi.application.ModalityState.nonModal())
            """.trimIndent()
        )
    }

    private fun clickGutterAtLine(textEditor: TextEditorFixture, line: Int) {
        val gutter = textEditor.gutter
        val point: Point = gutter.callJs(
            """
                const editor = component.getEditor()
                const offset = editor.getDocument().getLineStartOffset($line)
                const y = editor.visualPositionToXY(editor.offsetToVisualPosition(offset)).y + editor.getLineHeight() / 2
                new Point(component.getIconAreaOffset() + 5, y)
            """.trimIndent(), true
        )
        clickUi(gutter, point)
    }

    private fun consoleText(frame: IdeaFrame): String = frame.callJs(
        """
            const descriptors = com.intellij.execution.ui.RunContentManager.getInstance(component.getProject()).getAllDescriptors()
            let output = ''
            for (let i = 0; i < descriptors.size(); i++) {
                const console = descriptors.get(i).getExecutionConsole()
                if (console && console.getText) output = String(console.getText())
            }
            output
        """.trimIndent(), true
    )

    private fun readArguments(frame: IdeaFrame, variable: String): String = onDebuggerThread(frame,
        """
            const array = proxy.visibleValueByName(${js(variable)})
            const values = array.getValues()
            let items = []
            for (let i = 0; i < values.size(); i++) items.push(values.get(i).value())
            result.set(items.join('|'))
        """.trimIndent()
    )

    private fun readLocal(frame: IdeaFrame, variable: String): String = onDebuggerThread(frame,
        """
            const value = proxy.visibleValueByName(${js(variable)})
            result.set(value == null ? '<unset>' :
                (String(value.type().name()) == 'java.lang.String' ? String(value.value()) : String(value)))
        """.trimIndent()
    )

    private fun onDebuggerThread(frame: IdeaFrame, read: String): String = frame.callJs(
        """
            const session = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject()).getCurrentSession()
            const proxy = session.getCurrentStackFrame().getStackFrameProxy()
            const manager = session.getDebugProcess().getDebuggerSession().getProcess().getManagerThread()
            const priorityType = manager.getClass().getClassLoader().loadClass('com.intellij.debugger.impl.PrioritizedTask${'$'}Priority')
            const priority = java.lang.Enum.valueOf(priorityType, 'NORMAL')
            const result = new java.util.concurrent.atomic.AtomicReference()
            const latch = new java.util.concurrent.CountDownLatch(1)
            manager.invoke(priority, new java.lang.Runnable({run: function() {
                try {
                    $read
                } catch (error) {
                    result.set('ERROR: ' + error)
                } finally {
                    latch.countDown()
                }
            }}))
            if (!latch.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw new Error('Timed out reading debugger value')
            const answer = String(result.get())
            if (answer.indexOf('ERROR: ') == 0) throw new Error(answer)
            answer
        """.trimIndent()
    )

    private fun sourceLocation(frame: IdeaFrame): String = frame.callJs(
        """
            const session = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject()).getCurrentSession()
            const position = session.getCurrentPosition()
            position.getFile().getName() + ':' + (position.getLine() + 1)
        """.trimIndent()
    )

    private fun suspensionId(frame: IdeaFrame): String = frame.callJs(
        """
            const session = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject()).getCurrentSession()
            session != null && session.isSuspended() && session.getSuspendContext() != null ?
                String(java.lang.System.identityHashCode(session.getSuspendContext())) : 'running'
        """.trimIndent()
    )

    private fun stepInto(frame: IdeaFrame) {
        val before = suspensionId(frame)
        clickUi(frame.find(byXpath("//div[@class='ActionButton' and @accessiblename='Step Into']")))
        waitForIgnoringError(Duration.ofSeconds(30), description = "step into next debugger position") {
            val now = suspensionId(frame)
            now != "running" && now != before
        }
    }

    private fun hasBreakpoint(frame: IdeaFrame, line: Int): Boolean = frame.callJs(
        """
            const points = com.intellij.xdebugger.XDebuggerManager.getInstance(component.getProject())
                .getBreakpointManager().getAllBreakpoints()
            let count = 0
            for (let i = 0; i < points.length; i++) {
                if (points[i].getLine && points[i].getLine() == $line) count++
            }
            count == 1
        """.trimIndent()
    )

    private fun js(value: String): String = Gson().toJson(value)
}
