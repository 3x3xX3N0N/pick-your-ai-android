package ai.pickyour.android.app

import android.content.Intent
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * Android #42 disposition: accepted #25 defers accounts and signup redirects, so the
 * merged manifest (this module plus :data, :core and every library) carries no account
 * permission, authenticator, sync adapter or credential-provider component. The source
 * guard is scripts/check_android_account_surface.py; this checks what Gradle merged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class AccountSurfaceAbsenceTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun servicesFor(action: String) =
        app.packageManager.queryIntentServices(Intent(action).setPackage(app.packageName), 0)

    @Test fun mergedManifestIsReadWithIntentFilters() {
        // Positive control: the same lookup finds the launcher, so empty results below mean absence.
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        val activities = app.packageManager.queryIntentActivities(launcher, 0)
        assertEquals(listOf(MainActivity::class.java.name), activities.map { it.activityInfo.name })
    }

    @Test fun mergedManifestRequestsNoAccountPermission() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions.orEmpty().toSet()
        val account = setOf(
            "android.permission.GET_ACCOUNTS",
            "android.permission.GET_ACCOUNTS_PRIVILEGED",
            "android.permission.MANAGE_ACCOUNTS",
            "android.permission.AUTHENTICATE_ACCOUNTS",
            "android.permission.USE_CREDENTIALS",
            "android.permission.READ_PROFILE",
            "android.permission.WRITE_PROFILE",
        )
        assertEquals(emptySet<String>(), requested intersect account)
    }

    @Test fun mergedManifestDeclaresNoAuthenticatorSyncAdapterOrCredentialProvider() {
        for (action in listOf(
            "android.accounts.AccountAuthenticator",
            "android.content.SyncAdapter",
            "android.service.credentials.CredentialProviderService",
        )) {
            assertTrue(action, servicesFor(action).isEmpty())
        }
    }
}
