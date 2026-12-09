package ai.pickyour.android.app

import ai.pickyour.android.app.navigation.NavigationHost
import ai.pickyour.android.app.ui.EdgeToEdge
import ai.pickyour.android.app.ui.ThemeSelection
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * The single product activity. It applies the stored theme, lays out edge-to-edge and hosts
 * [NavigationHost]. Back: API 33+ registers an [OnBackInvokedCallback] only while the app has
 * somewhere to go back to, so the system can animate predictive back-to-home at the root;
 * older platforms use [onBackPressed].
 */
class MainActivity : Activity() {
    lateinit var navigation: NavigationHost
        private set
    private var backCallback: Any? = null
    private var backRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val data = (application as PickYourAiApplication).data
        setTheme(ThemeSelection.themeRes(data.settings.theme, resources.configuration))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val container = findViewById<ViewGroup>(R.id.nav_host)
        EdgeToEdge.apply(window, container)
        navigation = NavigationHost(this, container, data, onBackStateChanged = ::updateBackRegistration)
        navigation.start(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        navigation.save(outState)
    }

    override fun onDestroy() {
        setBackRegistered(false)
        navigation.destroy()
        super.onDestroy()
    }

    @Deprecated("Platform back before API 33; API 33+ uses OnBackInvokedCallback.")
    override fun onBackPressed() {
        if (!navigation.goBack()) {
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
