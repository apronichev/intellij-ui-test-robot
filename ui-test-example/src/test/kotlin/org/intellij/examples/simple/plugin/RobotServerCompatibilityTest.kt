package org.intellij.examples.simple.plugin

import com.intellij.remoterobot.RemoteRobot
import com.intellij.remoterobot.fixtures.ComponentFixture
import com.intellij.remoterobot.search.locators.byXpath
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RobotServerCompatibilityTest {
    @Test
    fun executesScriptInIdea2026_3() {
        val robot = RemoteRobot("http://127.0.0.1:8082")
        val build: String = robot.callJs(
            "com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild().asString()"
        )

        assertTrue(build.startsWith("IU-263."), "Expected IDEA 2026.3, got $build")
        assertTrue(robot.findAll<ComponentFixture>(byXpath("//div")).isNotEmpty())
    }
}
