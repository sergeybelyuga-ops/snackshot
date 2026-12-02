package app.snackshot.access.firebase

import android.util.Log
import app.snackshot.access.BrokerSession
import app.snackshot.access.BrokerSessionException
import app.snackshot.access.broker.BrokerAuth
import app.snackshot.domain.AppCheckProvider
import app.snackshot.domain.EnvironmentConfig
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/**
 * Silent anonymous Firebase sign-in plus App Check (doc 11 §5.3). The anonymous user lives in app
 * data, so it is lost on uninstall; the broker re-attaches the new user by the device ID.
 */
@Singleton
class FirebaseBrokerSession @Inject constructor(private val environment: EnvironmentConfig) : BrokerSession {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    override val isSignedIn: Boolean get() = auth.currentUser != null

    override suspend fun auth(forceRefresh: Boolean): BrokerAuth = firebaseCall {
        val token = try {
            idToken(auth.currentUser ?: signIn(), forceRefresh)
        } catch (e: FirebaseException) {
            if (e is FirebaseNetworkException || !isDeadSession(e)) throw e
            // The anonymous user was deleted or disabled in Firebase (for example by the auto-delete
            // of anonymous users), so its session can never be refreshed. A new anonymous sign-in
            // fixes it; the broker re-attaches it to this device's client, as after a reinstall.
            Log.w(TAG, "Anonymous session no longer valid; signing in again")
            auth.signOut()
            idToken(signIn(), forceRefresh = false)
        }
        BrokerAuth(token, appCheckToken())
    }

    private suspend fun signIn(): FirebaseUser =
        auth.signInAnonymously().await().user ?: throw BrokerSessionException("Anonymous sign-in returned no user")

    private suspend fun idToken(user: FirebaseUser, forceRefresh: Boolean): String =
        user.getIdToken(forceRefresh).await().token ?: throw BrokerSessionException("No ID token")

    /** Firebase's answers for a user that no longer exists or can't be refreshed. */
    private fun isDeadSession(e: FirebaseException): Boolean = e is FirebaseAuthInvalidUserException ||
        DEAD_SESSION.any { e.message?.contains(it) == true }

    /**
     * Null on the emulator. When App Check fails, the call goes out without it and the broker
     * refuses it (401); in dev builds the usual cause is a debug token not yet registered.
     */
    private suspend fun appCheckToken(): String? {
        if (environment.appCheckProvider == AppCheckProvider.NONE) return null
        return try {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token
        } catch (e: FirebaseException) {
            Log.w(TAG, "App Check token unavailable: ${e.javaClass.simpleName}")
            null
        }
    }

    private suspend fun <T> firebaseCall(block: suspend () -> T): T = try {
        block()
    } catch (e: FirebaseNetworkException) {
        throw IOException("No connection for Firebase sign-in", e)
    } catch (e: FirebaseException) {
        // Firebase's error codes (for example TOKEN_EXPIRED, USER_NOT_FOUND) carry no secrets.
        Log.w(TAG, "Firebase sign-in failed: ${e.javaClass.simpleName}: ${e.message?.take(160)}")
        throw BrokerSessionException("Firebase sign-in failed: ${e.javaClass.simpleName}", e)
    }

    private companion object {
        const val TAG = "SnackshotAccess"
        val DEAD_SESSION = listOf("INVALID_REFRESH_TOKEN", "USER_NOT_FOUND", "USER_DISABLED", "TOKEN_EXPIRED")
    }
}
