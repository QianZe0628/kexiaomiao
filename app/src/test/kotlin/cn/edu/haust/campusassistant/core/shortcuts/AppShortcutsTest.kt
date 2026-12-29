package cn.edu.haust.campusassistant.core.shortcuts

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import cn.edu.haust.campusassistant.ChargerStatusTileService
import cn.edu.haust.campusassistant.MainActivity
import cn.edu.haust.campusassistant.NextCourseTileService
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.core.push.PushContract
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppShortcutsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun staticXmlMatchesDynamicDestinationsAndOnlyDeclaresPublicRoute() {
        val seen = mutableListOf<String>()
        val routeExtras = mutableListOf<String>()
        context.resources.getXml(R.xml.shortcuts).use { xml ->
            var route: AppShortcutsManager.Destination? = null
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name) {
                    "shortcut" -> {
                        val id = xml.getAttributeValue(android, "shortcutId")
                        route = AppShortcutsManager.destinations.single { it.id == id }
                        seen += id
                        assertEquals(route.icon, xml.getAttributeResourceValue(android, "icon", 0))
                        assertEquals(route.label, xml.getAttributeResourceValue(android, "shortcutShortLabel", 0))
                    }
                    "intent" -> {
                        assertEquals(Intent.ACTION_VIEW, xml.getAttributeValue(android, "action"))
                        assertEquals(context.packageName, xml.getAttributeValue(android, "targetPackage"))
                        assertEquals(MainActivity::class.java.name, xml.getAttributeValue(android, "targetClass"))
                    }
                    "extra" -> {
                        assertEquals(PushContract.EXTRA_ROUTE, xml.getAttributeValue(android, "name"))
                        val value = xml.getAttributeValue(android, "value")
                        assertEquals(route?.route, value)
                        routeExtras += value
                    }
                }
            }
        }
        assertEquals(listOf("shortcut_schedule", "shortcut_chargers", "shortcut_electives", "shortcut_grades"), seen)
        assertEquals(listOf("schedule", "chargers", "electives", "grades"), routeExtras)
        for (destination in AppShortcutsManager.destinations) {
            val intent = AppShortcutsManager.routeIntent(context, destination.route)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertEquals(setOf(PushContract.EXTRA_ROUTE), intent.extras?.keySet())
            assertEquals(destination.route, intent.getStringExtra(PushContract.EXTRA_ROUTE))
        }
        assertThrows(IllegalArgumentException::class.java) { AppShortcutsManager.routeIntent(context, "unknown") }
    }

    @Test
    fun activityMetadataAndTileDeclarationsResolve() {
        val packageManager = context.packageManager
        val activity = packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), PackageManager.GET_META_DATA)
        assertEquals(R.xml.shortcuts, activity.metaData.getInt("android.app.shortcuts"))
        for (service in listOf(ChargerStatusTileService::class.java, NextCourseTileService::class.java)) {
            val info = packageManager.getServiceInfo(ComponentName(context, service), 0)
            assertTrue(info.exported)
            assertEquals(Manifest.permission.BIND_QUICK_SETTINGS_TILE, info.permission)
        }
        val tileAction = Intent("android.service.quicksettings.action.QS_TILE").setPackage(context.packageName)
        assertEquals(setOf(ChargerStatusTileService::class.java.name, NextCourseTileService::class.java.name),
            packageManager.queryIntentServices(tileAction, 0).map { it.serviceInfo.name }.toSet())
    }

    @Test
    fun dynamicFallbackPublishesRoutesOnceAndDoesNotIncludePrivateExtras() {
        val manager = context.getSystemService(ShortcutManager::class.java)!!
        AppShortcutsManager.ensureDynamicShortcuts(context)
        AppShortcutsManager.ensureDynamicShortcuts(context)
        val registered = manager.manifestShortcuts + manager.dynamicShortcuts
        assertEquals(AppShortcutsManager.destinations.map { it.id }.toSet(), registered.map { it.id }.toSet())
        assertEquals(4, registered.size)
        for (item in registered) assertEquals(setOf(PushContract.EXTRA_ROUTE), item.intent?.extras?.keySet())
    }
}
