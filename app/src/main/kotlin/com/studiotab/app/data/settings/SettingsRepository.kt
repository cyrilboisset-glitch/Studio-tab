package com.studiotab.app.data.settings

import android.content.Context
import com.studiotab.app.domain.MixSettings
import com.studiotab.app.domain.TabSync
import com.studiotab.engine.practice.Loops
import com.studiotab.engine.practice.NamedLoop
import com.studiotab.engine.practice.PedalMap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
    /** Nombre de threads de calcul du modèle d'IA. */
    val separationThreads: Int = 4,
    /** Preset du Plug Pro réservé à Studio Tab (0 à 6) : le seul où l'appli peut enregistrer. Défaut : le 7. */
    val plugProSlot: Int = 6,
    /** Dernier Plug Pro connecté, pour se reconnecter en un geste. */
    val plugProAddress: String? = null,
    val plugProName: String? = null,
    /** Place maximale (Mo) pour les pistes préparées du lecteur ; les moins récentes sont supprimées au-delà. */
    val preparedLimitMb: Int = 4000,
    /** Sortie du son du lecteur : « plug » (Plug Pro d'abord) ou « system » (choix d'Android). */
    val audioOutput: String = "plug",
)

/** Résultat d'une séparation terminée, pour juger des performances. */
data class SeparationRun(
    val processingMs: Long,
    val audioMs: Long,
    val chunks: Int,
    val threads: Int,
    val finishedAt: Long,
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
        val THREADS = intPreferencesKey("separation_threads")
        val PLUG_SLOT = intPreferencesKey("plugpro_slot")
        val PLUG_ADDRESS = stringPreferencesKey("plugpro_address")
        val PLUG_NAME = stringPreferencesKey("plugpro_name")
        val SIM_PRESET = stringPreferencesKey("sim_preset")
        val PREPARED_LIMIT = intPreferencesKey("prepared_limit_mb")
        val AUDIO_OUTPUT = stringPreferencesKey("audio_output")
        val STUDIO_COMP = intPreferencesKey("studio_comp_ms")
        val STUDIO_CHANNEL = stringPreferencesKey("studio_channel")
        val SIM_INPUT_GAIN = intPreferencesKey("sim_input_gain")
        const val RUN_PREFIX = "run_"
        const val MIX_PREFIX = "mix_"
        const val TABSYNC_PREFIX = "tabsync_"
        const val LOOPS_PREFIX = "loops_"
        val PEDAL = stringPreferencesKey("pedal_keys")
        val AUTO_ADVANCE = booleanPreferencesKey("setlist_auto_advance")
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
            separationThreads = p[Keys.THREADS] ?: 4,
            plugProSlot = (p[Keys.PLUG_SLOT] ?: 6).coerceIn(0, 6),
            plugProAddress = p[Keys.PLUG_ADDRESS],
            plugProName = p[Keys.PLUG_NAME],
            preparedLimitMb = (p[Keys.PREPARED_LIMIT] ?: 4000).coerceIn(500, 64000),
            audioOutput = p[Keys.AUDIO_OUTPUT] ?: "plug",
        )
    }

    /** Historique des séparations, par nom de morceau. */
    val runs: Flow<Map<String, SeparationRun>> = context.dataStore.data.map { p ->
        buildMap {
            for ((key, value) in p.asMap()) {
                if (!key.name.startsWith(Keys.RUN_PREFIX) || value !is String) continue
                val f = value.split('|')
                if (f.size != 5) continue
                try {
                    put(
                        key.name.removePrefix(Keys.RUN_PREFIX),
                        SeparationRun(f[0].toLong(), f[1].toLong(), f[2].toInt(), f[3].toInt(), f[4].toLong()),
                    )
                } catch (_: NumberFormatException) {
                }
            }
        }
    }

    suspend fun saveRun(baseName: String, run: SeparationRun) = context.dataStore.edit {
        it[stringPreferencesKey(Keys.RUN_PREFIX + baseName)] =
            "${run.processingMs}|${run.audioMs}|${run.chunks}|${run.threads}|${run.finishedAt}"
    }

    suspend fun moveRun(oldName: String, newName: String) = context.dataStore.edit {
        val old = stringPreferencesKey(Keys.RUN_PREFIX + oldName)
        val value = it[old] ?: return@edit
        it.remove(old)
        it[stringPreferencesKey(Keys.RUN_PREFIX + newName)] = value
    }

    /** Dernier réglage du mélange d'un morceau (volumes, muet, solo, vitesse). */
    suspend fun loadMix(baseName: String, count: Int): MixSettings? =
        context.dataStore.data.first()[stringPreferencesKey(Keys.MIX_PREFIX + baseName)]?.let { MixSettings.decode(it, count) }

    suspend fun saveMix(baseName: String, mix: MixSettings) = context.dataStore.edit {
        it[stringPreferencesKey(Keys.MIX_PREFIX + baseName)] = mix.encode()
    }

    suspend fun moveMix(oldName: String, newName: String) = context.dataStore.edit {
        for (prefix in listOf(Keys.MIX_PREFIX, Keys.TABSYNC_PREFIX, Keys.LOOPS_PREFIX)) {
            val old = stringPreferencesKey(prefix + oldName)
            val value = it[old] ?: continue
            it.remove(old)
            it[stringPreferencesKey(prefix + newName)] = value
        }
    }

    /** Calage de la tablature Guitar Pro sur le morceau (décalage, échelle de tempo, piste affichée). */
    suspend fun loadTabSync(baseName: String): TabSync? =
        context.dataStore.data.first()[stringPreferencesKey(Keys.TABSYNC_PREFIX + baseName)]?.let { TabSync.decode(it) }

    suspend fun saveTabSync(baseName: String, sync: TabSync) = context.dataStore.edit {
        it[stringPreferencesKey(Keys.TABSYNC_PREFIX + baseName)] = sync.encode()
    }

    /** Boucles nommées d'un morceau (« Intro », « Solo »…). */
    suspend fun loadLoops(baseName: String): List<NamedLoop> =
        Loops.decode(context.dataStore.data.first()[stringPreferencesKey(Keys.LOOPS_PREFIX + baseName)])

    suspend fun saveLoops(baseName: String, loops: List<NamedLoop>) = context.dataStore.edit {
        val key = stringPreferencesKey(Keys.LOOPS_PREFIX + baseName)
        if (loops.isEmpty()) it.remove(key) else it[key] = Loops.encode(loops)
    }

    /** Touches de la pédale Bluetooth. */
    val pedal: Flow<PedalMap> = context.dataStore.data.map { PedalMap.decode(it[Keys.PEDAL]) }

    suspend fun savePedal(map: PedalMap?) = context.dataStore.edit {
        if (map == null) it.remove(Keys.PEDAL) else it[Keys.PEDAL] = map.encode()
    }

    /** Dans une liste de morceaux : charger le suivant quand un morceau se termine. */
    val autoAdvance: Flow<Boolean> = context.dataStore.data.map { it[Keys.AUTO_ADVANCE] ?: true }

    suspend fun setAutoAdvance(on: Boolean) = context.dataStore.edit { it[Keys.AUTO_ADVANCE] = on }

    suspend fun setSeparationThreads(value: Int) = context.dataStore.edit { it[Keys.THREADS] = value.coerceIn(1, 8) }

    suspend fun setPreparedLimitMb(mb: Int) = context.dataStore.edit { it[Keys.PREPARED_LIMIT] = mb.coerceIn(500, 64000) }

    /** Compensation de latence des prises (ms), gardée d'une prise à l'autre une fois réglée à l'oreille. */
    suspend fun loadStudioCompensation(): Int = context.dataStore.data.first()[Keys.STUDIO_COMP] ?: 80

    suspend fun saveStudioCompensation(ms: Int) = context.dataStore.edit { it[Keys.STUDIO_COMP] = ms.coerceIn(0, 400) }

    suspend fun loadStudioChannel(): String = context.dataStore.data.first()[Keys.STUDIO_CHANNEL] ?: "AUTO"

    suspend fun saveStudioChannel(mode: String) = context.dataStore.edit { it[Keys.STUDIO_CHANNEL] = mode }

    suspend fun setAudioOutput(key: String) = context.dataStore.edit { it[Keys.AUDIO_OUTPUT] = key }

    suspend fun setPlugProSlot(slot: Int) = context.dataStore.edit { it[Keys.PLUG_SLOT] = slot.coerceIn(0, 6) }

    suspend fun setPlugProDevice(address: String, name: String) = context.dataStore.edit {
        it[Keys.PLUG_ADDRESS] = address
        it[Keys.PLUG_NAME] = name
    }

    /** Dernier preset du simulateur d'ampli (texte de [com.studiotab.engine.plugpro.PresetCodec]) et gain d'entrée. */
    suspend fun loadSimPreset(): String? = context.dataStore.data.first()[Keys.SIM_PRESET]

    suspend fun saveSimPreset(text: String) = context.dataStore.edit { it[Keys.SIM_PRESET] = text }

    suspend fun loadSimInputGain(): Int = context.dataStore.data.first()[Keys.SIM_INPUT_GAIN] ?: 0

    suspend fun saveSimInputGain(db: Int) = context.dataStore.edit { it[Keys.SIM_INPUT_GAIN] = db.coerceIn(-12, 36) }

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
