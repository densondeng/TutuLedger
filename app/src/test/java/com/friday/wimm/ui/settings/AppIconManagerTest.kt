package com.friday.wimm.ui.settings

import android.content.pm.PackageManager
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class AppIconManagerTest {
    private class Components : LauncherComponents {
        val states = AppIcon.entries.associateWith { PackageManager.COMPONENT_ENABLED_STATE_DEFAULT }.toMutableMap()
        var failAfter: Int? = null
        val visibleCounts = mutableListOf<Int>()

        override fun state(icon: AppIcon): Int = states.getValue(icon)

        override fun update(changes: List<Pair<AppIcon, Int>>) {
            changes.forEachIndexed { index, (icon, state) ->
                if (failAfter == index) {
                    failAfter = null
                    throw IllegalStateException("模拟系统拒绝更换")
                }
                states[icon] = state
                visibleCounts += enabled().size
            }
        }

        fun enabled(): List<AppIcon> = AppIcon.entries.filter { icon ->
            state(icon) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                state(icon) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon == AppIcon.DEFAULT
        }
    }

    @Test fun firstInstallUsesE() {
        val components = Components()
        assertEquals(AppIcon.E, AppIconManager(components).currentIcon())
        assertEquals(listOf(AppIcon.E), components.enabled())
    }

    @Test fun everyTransitionRetainsALauncherAndPersistsSelection() {
        for (from in AppIcon.entries) {
            for (to in AppIcon.entries) {
                val components = Components()
                val manager = AppIconManager(components)
                manager.select(from)
                manager.select(to)
                assertEquals(listOf(to), components.enabled())
                assertEquals(to, AppIconManager(components).currentIcon())
                assertTrue("切换中始终保留启动入口", components.visibleCounts.all { it >= 1 })
            }
        }
    }

    @Test fun partialFailureRestoresEveryPreviousComponentState() {
        for (from in AppIcon.entries) {
            for (to in AppIcon.entries) {
                for (failedWrite in AppIcon.entries.indices) {
                    val components = Components()
                    val manager = AppIconManager(components)
                    manager.select(from)
                    val before = components.states.toMap()
                    components.failAfter = failedWrite
                    assertThrows(IllegalStateException::class.java) { manager.select(to) }
                    assertEquals(before, components.states)
                    assertEquals(listOf(from), components.enabled())
                    assertTrue(components.visibleCounts.all { it >= 1 })
                }
            }
        }
    }

    @Test fun failureFromManifestDefaultsRestoresEDefaultState() {
        for (failedWrite in AppIcon.entries.indices) {
            val components = Components()
            val initial = components.states.toMap()
            components.failAfter = failedWrite
            assertThrows(IllegalStateException::class.java) { AppIconManager(components).select(AppIcon.D) }
            assertEquals(initial, components.states)
            assertEquals(listOf(AppIcon.E), components.enabled())
            assertTrue(components.visibleCounts.all { it >= 1 })
        }
    }

    @Test fun manifestHasSixAliasesAndExactlyOneDefaultLauncher() {
        val android = "http://schemas.android.com/apk/res/android"
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val document = factory.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val aliases = document.getElementsByTagName("activity-alias")
        assertEquals(6, aliases.length)
        val enabled = mutableListOf<String>()
        AppIcon.entries.forEachIndexed { index, icon ->
            val alias = aliases.item(index) as org.w3c.dom.Element
            assertEquals(".MainActivityIcon${icon.name}", alias.getAttributeNS(android, "name"))
            assertEquals(".MainActivity", alias.getAttributeNS(android, "targetActivity"))
            assertEquals("true", alias.getAttributeNS(android, "exported"))
            val resource = alias.getAttributeNS(android, "icon").substringAfter('/')
            assertTrue(File("src/main/res/mipmap-anydpi/$resource.xml").exists())
            assertTrue(alias.getElementsByTagName("intent-filter").length == 1)
            if (alias.getAttributeNS(android, "enabled") == "true") enabled += icon.name
        }
        assertEquals(listOf("E"), enabled)
        val activities = document.getElementsByTagName("activity")
        repeat(activities.length) { index ->
            val activity = activities.item(index) as org.w3c.dom.Element
            if (activity.getAttributeNS(android, "name") == ".MainActivity") {
                assertEquals(0, activity.getElementsByTagName("intent-filter").length)
            }
        }
    }
}
