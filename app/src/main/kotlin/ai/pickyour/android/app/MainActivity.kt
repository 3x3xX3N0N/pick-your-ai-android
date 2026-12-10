package ai.pickyour.android.app

import ai.pickyour.android.app.environment.EnvironmentGate
import ai.pickyour.android.app.navigation.AppBar
import ai.pickyour.android.app.navigation.NavigationHost
import ai.pickyour.android.app.ui.EdgeToEdge
import ai.pickyour.android.app.ui.ThemeSelection
import ai.pickyour.android.data.settings.ThemePreference
import ai.pickyour.core.configuration.ProductAdmission
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * The single product activity. It first admits the build's environment (#57); if that fails
 * it shows only [EnvironmentGate] and opens no storage. Otherwise it applies the stored theme,
 * lays out edge-to-edge and hosts [NavigationHost]. Back: API 33+ registers an [OnBackInvokedCallback] only while the app has
 * somewhere to go back to, so the system can animate predictive back-to-home at the root;
 * older platforms use [onBackPressed].
 */
class MainActivity : Activity() {
    lateinit var navigation: NavigationHost
        private set
    lateinit var appBar: AppBar
        private set
    private var backCallback: Any? = null
    private var backRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as PickYourAiApplication
        // #57: admit the environment before settings, drafts or fixtures are touched.
        val admission = app.environment
        if (admission is ProductAdmission.Rejected) {
            setTheme(ThemeSelection.themeRes(ThemePreference.SYSTEM, resources.configuration))
            super.onCreate(savedInstanceState)
            setContentView(R.layout.activity_main)
            val container = findViewById<ViewGroup>(R.id.nav_host)
            EdgeToEdge.apply(window, findViewById(R.id.app_root))
            findViewById<android.widget.Toolbar>(R.id.app_bar).title = getString(R.string.environment_blocked_title)
            container.addView(EnvironmentGate.createView(this, container, app.buildIdentity.selectedEnvironment, admission))
            setTitle(R.string.environment_blocked_title)
            return
        }
        val data = app.data
        setTheme(ThemeSelection.themeRes(data.settings.theme, resources.configuration))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val container = findViewById<ViewGroup>(R.id.nav_host)
        EdgeToEdge.apply(window, findViewById(R.id.app_root))
        val toolbar = findViewById<android.widget.Toolbar>(R.id.app_bar)
        lateinit var bar: AppBar
        navigation = NavigationHost(this, container, data, onBackStateChanged = ::updateBackRegistration,
            onScreenShown = { title, depth -> bar.update(title, depth) })
        bar = AppBar(toolbar, navigation)
        appBar = bar
        navigation.start(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::navigation.isInitialized) navigation.save(outState)
    }

    override fun onDestroy() {
        setBackRegistered(false)
        if (::navigation.isInitialized) navigation.destroy()
        super.onDestroy()
    }

    @Deprecated("Platform back before API 33; API 33+ uses OnBackInvokedCallback.")
    override fun onBackPressed() {
        if (!::navigation.isInitialized || !navigation.goBack()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun updateBackRegistration() {
        if (::navigation.isInitialized) setBackRegistered(navigation.handlesBack)
    }

    private fun setBackRegistered(register: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || register == backRegistered) return
        val callback = (backCallback as? OnBackInvokedCallback)
            ?: OnBackInvokedCallback { navigation.goBack() }.also { backCallback = it }
        if (register) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        } else {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
        }
        backRegistered = register
    }
}
