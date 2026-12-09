package ai.pickyour.android.app

import ai.pickyour.android.app.detail.DetailArea
import ai.pickyour.android.app.navigation.ScreenArea
import ai.pickyour.core.navigation.ExternalLinkPolicy
import ai.pickyour.core.navigation.LinkDecision
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.text.Spanned
import android.text.style.URLSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.nio.file.Files

/**
 * Android #31 cases ADV-APP-01..06: the installed app's inbound surface (threat model B3, T02,
 * T07). Exported components, hostile launch intents, forged saved state and link dispatch
 * parsing. These are local Robolectric results, not emulator or physical-device evidence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class InboundSurfaceAdversarialTest {
    private val controllers = mutableListOf<ActivityController<MainActivity>>()
    private val app get() = RuntimeEnvironment.getApplication() as PickYourAiApplication
    private val secret = "secret://synthetic/ADV31-SENTINEL"

    @After fun close() { controllers.forEach { runCatching { it.pause().stop().destroy() } } }

    private fun launch(data: TestDataGraph = TestDataGraph(), intent: Intent? = null, state: Bundle? = null): MainActivity {
        app.data = data
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent)
        controllers += controller
        return (if (state == null) controller.setup() else controller.setup(state)).get()
    }

    private fun View.descendants(): List<View> =
        if (this is ViewGroup) listOf(this) + (0 until childCount).flatMap { getChildAt(it).descendants() } else listOf(this)

    private fun MainActivity.texts(): List<TextView> =
        findViewById<ViewGroup>(R.id.nav_host).descendants().filterIsInstance<TextView>()

    private fun hostileIntents(): List<Intent> = listOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://pickyour.ai/shared/synthetic-share-1")),
        Intent(Intent.ACTION_VIEW, Uri.parse("http://pickyour.ai/builds/synthetic-build-1/edit")),
        Intent(Intent.ACTION_VIEW, Uri.parse("pickyourai://builds/../../files")),
        Intent(Intent.ACTION_VIEW, Uri.parse("javascript:alert(1)")),
        Intent(Intent.ACTION_VIEW, Uri.parse("content://com.example.evil/drafts/..%2F..%2Fshared_prefs")),
        Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://com.example.evil/import.json"), "application/json"),
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, secret),
        Intent(Intent.ACTION_SEND).setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://com.example.evil/../../data/import.json")),
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*"),
        Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json"),
    )

    @Test fun advApp01_manifestExposesOnlyTheLauncherAndRequestsNothing() {
        val pm = app.packageManager
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        val info = pm.getPackageInfo(app.packageName, flags)
        val exported = info.activities.orEmpty().filter { it.exported }.map { it.name }
        assertEquals(listOf(MainActivity::class.java.name), exported)
        assertTrue(info.services.isNullOrEmpty() && info.receivers.isNullOrEmpty() && info.providers.isNullOrEmpty())
        assertTrue("no permissions are requested", info.requestedPermissions.isNullOrEmpty())
        assertEquals(0, info.applicationInfo!!.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test fun advApp02_noShareImportOrLinkIntentResolvesIntoTheApp() {
        val pm = app.packageManager
        hostileIntents().forEach { intent ->
            val ours = pm.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName == app.packageName }
            assertTrue("$intent resolved to ${ours.map { it.activityInfo.name }}", ours.isEmpty())
        }
        // Adjacent valid case: the launcher entry point does resolve, so the query is not vacuous.
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        assertEquals(ComponentName(app, MainActivity::class.java).className,
            pm.queryIntentActivities(launcher, 0).single().activityInfo.name)
    }

    @Test fun advApp03_hostileLaunchAndNewIntentsAreIgnoredAndTouchNoStorage() {
        hostileIntents().forEach { hostile ->
            val data = TestDataGraph()
            val intent = Intent(hostile).setComponent(ComponentName(app, MainActivity::class.java))
                .putExtra("pya.nav.count", 2).putExtra("pya.nav.entry.1", Bundle().apply { putString("area", "detail") })
                .putExtra("area", "settings").putExtra("item_id", secret)
            val activity = launch(data, intent)
            assertEquals(ScreenArea.HOME, activity.navigation.current.area)
            assertFalse(activity.navigation.handlesBack)
            controllers.last().newIntent(Intent(hostile).setComponent(ComponentName(app, MainActivity::class.java)))
            assertEquals(ScreenArea.HOME, activity.navigation.current.area)
            assertNull("no onward activity", shadowOf(activity).nextStartedActivity)
            assertFalse("no draft storage", Files.exists(data.directories.drafts))
            assertFalse(activity.texts().any { it.text.contains("ADV31") })
        }
    }

    @Test fun advApp04_forgedSavedStateFallsBackToHomeWithoutCrashing() {
        fun entry(area: String?, args: Bundle? = null) = Bundle().apply { putString("area", area); args?.let { putBundle("args", it) } }
        fun stack(vararg entries: Bundle, count: Int = entries.size) = Bundle().apply {
            putInt("pya.nav.count", count)
            entries.forEachIndexed { index, value -> putBundle("pya.nav.entry.$index", value) }
        }
        val tooMany = Bundle().apply { repeat(17) { putString("k$it", "v") } }
        val forged = listOf(
            stack(entry("home"), count = Int.MAX_VALUE),
            stack(entry("home"), count = -1),
            stack(entry("home"), entry("detail"), count = 3),
            stack(entry("home"), entry("../settings")),
            stack(entry("home"), entry(null)),
            stack(entry("detail", Bundle().apply { putString("item_id", "synthetic-item-1") })),
            stack(entry("home"), entry("detail", tooMany)),
            stack(entry("home"), entry("detail", Bundle().apply { putString("item_id", "x".repeat(257)) })),
            stack(entry("home"), entry("detail", Bundle().apply { putInt("item_id", 7) })),
            stack(entry("home"), entry("detail", Bundle().apply { putStringArray("item_id", arrayOf(secret)) })),
            stack(*Array(33) { entry("home") }),
            Bundle().apply { putString("pya.nav.count", "2") },
        )
        forged.forEachIndexed { index, state ->
            val activity = launch(state = state)
            assertEquals("forged state $index", ScreenArea.HOME, activity.navigation.current.area)
            assertFalse("forged state $index", activity.navigation.handlesBack)
        }
        // Adjacent valid case: a well-formed saved stack still restores its destination.
        val valid = stack(entry("home"), entry("detail", Bundle().apply { putString("item_id", "synthetic-item-1") }))
        assertEquals(DetailArea.destination("synthetic-item-1"), launch(state = valid).navigation.current)
    }

    @Test fun advApp05_hostileIdentifiersRenderAsInertText() {
        val payloads = listOf("<a href=\"javascript:alert(1)\">synthetic</a>", "https://evil.test/phish",
            "intent://x#Intent;scheme=https;end", "‮gnp.exe", secret)
        payloads.forEach { payload ->
            val state = Bundle().apply {
                putInt("pya.nav.count", 2)
                putBundle("pya.nav.entry.0", Bundle().apply { putString("area", "home") })
                putBundle("pya.nav.entry.1", Bundle().apply {
                    putString("area", "detail"); putBundle("args", Bundle().apply { putString("item_id", payload) })
                })
            }
            val activity = launch(state = state)
            assertEquals(payload, DetailArea.itemId(activity.navigation.current))
            val shown = activity.texts().single { it.text.contains(payload) }
            assertNull(shown.movementMethod)
            assertFalse(shown.linksClickable && shown.autoLinkMask != 0)
            val text = shown.text
            assertTrue(text !is Spanned || text.getSpans(0, text.length, URLSpan::class.java).isEmpty())
            activity.navigation.goBack()
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }

    @Test fun advApp06_androidUriParserAgreesWithEveryAcceptedLink() {
        val host = "synthetic.example"
        val policy = ExternalLinkPolicy(setOf(host))
        val authorities = listOf(host, "SYNTHETIC.EXAMPLE", "$host:443", "$host:80", "$host.", "evil.test@$host",
            "$host@evil.test", "$host%40evil.test", "$host;@evil.test", "$host\\@evil.test", "evil.test", "[::1]")
        val tails = listOf("", "/", "/a?b=c#d", "?@evil.test", "#@evil.test", "/..%2f", "\\@evil.test", "/%0d%0a")
        var accepted = 0
        for (scheme in listOf("https://", "HTTPS://", "http://", "https:", "javascript://", "intent://"))
            for (authority in authorities) for (tail in tails) {
                val raw = scheme + authority + tail
                val candidate = policy.inspect(raw) as? LinkDecision.Candidate ?: continue
                accepted++
                // The same conversion CatalogSourceNavigation uses before dispatching ACTION_VIEW.
                val uri = Uri.parse(candidate.link.uri.toString()).normalizeScheme()
                val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                assertEquals(raw, "https", intent.data!!.scheme)
                assertEquals(raw, host, intent.data!!.host!!.lowercase())
                assertNull(raw, intent.data!!.userInfo)
                assertTrue(raw, intent.data!!.port == -1 || intent.data!!.port == 443)
                assertEquals(raw, candidate.link.uri.rawPath.orEmpty(), intent.data!!.encodedPath.orEmpty())
            }
        assertTrue("accepted=$accepted", accepted > 0)
    }
}
