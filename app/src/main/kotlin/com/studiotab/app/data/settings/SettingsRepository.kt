package com.studiotab.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    /** URI (texte) du dossier choisi par l'utilisateur ; « Backing Tracks » est créé dedans. */
    val rootTree: String? = null,
    /** Chemins relatifs MediaStore surveillés, ex. « Download/ » (préfixes, sous-dossiers inclus). */
    val inboxFolders: Set<String> = emptySet(),
    /** Seuls les fichiers ajoutés après cette date (secondes) sont proposés, sauf [includeOld]. */
    val inboxSince: Long = 0L,
    val includeOld: Boolean = false,
    val notifications: Boolean = true,
    val onboardingDone: Boolean = false,
    /** Faux tant que le premier scan d'un nouveau dossier racine n'a pas eu lieu (scan silencieux). */
    val initialScanDone: Boolean = false,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ROOT = stringPreferencesKey("root_tree")
        val INBOX = stringSetPreferencesKey("inbox_folders")
        val SINCE = longPreferencesKey("inbox_since")
        val OLD = booleanPreferencesKey("include_old")
        val NOTIF = booleanPreferencesKey("notifications")
        val ONBOARD = booleanPreferencesKey("onboarding_done")
        val INITIAL = booleanPreferencesKey("initial_scan_done")
    }

    val data: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            rootTree = p[Keys.ROOT],
            inboxFolders = p[Keys.INBOX] ?: emptySet(),
            inboxSince = p[Keys.SINCE] ?: 0L,
            includeOld = p[Keys.OLD] ?: false,
            notifications = p[Keys.NOTIF] ?: true,
            onboardingDone = p[Keys.ONBOARD] ?: false,
            initialScanDone = p[Keys.INITIAL] ?: false,
        )
    }

    suspend fun current(): AppSettings = data.first()

    suspend fun setRoot(tree: String?) = context.dataStore.edit {
        if (tree == null) it.remove(Keys.ROOT) else it[Keys.ROOT] = tree
        it[Keys.INITIAL] = false
    }

    suspend fun setInitialScanDone() = context.dataStore.edit { it[Keys.INITIAL] = true }

    suspend fun setInboxFolders(folders: Set<String>) = context.dataStore.edit {
        val hadNone = (it[Keys.INBOX] ?: emptySet()).isEmpty()
        it[Keys.INBOX] = folders
        // Première configuration : on ne propose que ce qui arrive à partir de maintenant.
        if (hadNone || it[Keys.SINCE] == null) it[Keys.SINCE] = System.currentTimeMillis() / 1000
    }

    suspend fun setIncludeOld(value: Boolean) = context.dataStore.edit { it[Keys.OLD] = value }

    suspend fun setNotifications(value: Boolean) = context.dataStore.edit { it[Keys.NOTIF] = value }

    suspend fun setOnboardingDone() = context.dataStore.edit { it[Keys.ONBOARD] = true }
}
