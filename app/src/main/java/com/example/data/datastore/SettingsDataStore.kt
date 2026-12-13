package com.example.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.PaymentMethod
import com.example.domain.RegisterMatcher
import com.example.domain.RegisterPageType
import com.example.scan.ColumnDividers
import com.example.scan.DifferentPersonPair
import com.example.scan.ScanDraftCodec
import com.example.scan.ScanMatchMode
import com.example.ui.theme.AppLanguage
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "medico_prefs")

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val appLockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val pinSaltBase64: String = "",
    val pinHashBase64: String = "",
    val securityQuestion: String = "",
    val securityAnswerSaltBase64: String = "",
    val securityAnswerHashBase64: String = "",
    val backupFolderUri: String = "",
    val backupFolderLabel: String = "",
    val lastBackupEpochMs: Long = 0L,
    val lastBackupStatus: String = "",
    val standardCatalogSeeded: Boolean = false,
    val standardDoctorsSeeded: Boolean = false,
    val autoPayOnEntrySave: Boolean = true,
    val autoPayMethod: PaymentMethod = PaymentMethod.CASH,
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val geminiFallbackModel: String = "",
    val scanDraftJson: String = "",
    val scanDoctorAliases: Map<String, String> = emptyMap(),
    val scanTestAliases: Map<String, String> = emptyMap(),
    val scanOfflineMode: Boolean = true,
    val scanMatchMode: ScanMatchMode = ScanMatchMode.NORMAL,
    val scanDifferentPersonPairs: List<DifferentPersonPair> = emptyList(),
    val usgColumnsConfigured: Boolean = false,
    val usgColumnDividers: ColumnDividers = ColumnDividers.DEFAULT_USG,
    val pathologyColumnsConfigured: Boolean = false,
    val pathologyColumnDividers: ColumnDividers = ColumnDividers.DEFAULT_PATHOLOGY,
    val autoMergeSamePatient: Boolean = true,
    val autoNormalizePromptHandled: Boolean = false
) {
    val hasPinConfigured: Boolean
        get() = pinSaltBase64.isNotBlank() && pinHashBase64.isNotBlank()

    val learnedAliasCount: Int
        get() = scanDoctorAliases.size + scanTestAliases.size + scanDifferentPersonPairs.size

    fun columnDividersFor(pageType: RegisterPageType): ColumnDividers = when (pageType) {
        RegisterPageType.USG -> usgColumnDividers
        RegisterPageType.PATHOLOGY -> pathologyColumnDividers
    }

    fun isColumnsConfiguredFor(pageType: RegisterPageType): Boolean = when (pageType) {
        RegisterPageType.USG -> usgColumnsConfigured
        RegisterPageType.PATHOLOGY -> pathologyColumnsConfigured
    }

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
    }
}

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val SECURITY_QUESTION = stringPreferencesKey("security_question")
        val SECURITY_ANSWER_SALT = stringPreferencesKey("security_answer_salt")
        val SECURITY_ANSWER_HASH = stringPreferencesKey("security_answer_hash")
        val BACKUP_FOLDER_URI = stringPreferencesKey("backup_folder_uri")
        val BACKUP_FOLDER_LABEL = stringPreferencesKey("backup_folder_label")
        val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        val LAST_BACKUP_STATUS = stringPreferencesKey("last_backup_status")
        val STANDARD_CATALOG_SEEDED = booleanPreferencesKey("standard_catalog_seeded")
        val STANDARD_DOCTORS_SEEDED = booleanPreferencesKey("standard_doctors_seeded")
        val AUTO_PAY_ON_ENTRY_SAVE = booleanPreferencesKey("auto_pay_on_entry_save")
        val AUTO_PAY_METHOD = stringPreferencesKey("auto_pay_method")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val GEMINI_FALLBACK_MODEL = stringPreferencesKey("gemini_fallback_model")
        val SCAN_DRAFT_JSON = stringPreferencesKey("scan_draft_json")
        val SCAN_DOCTOR_ALIASES = stringPreferencesKey("scan_doctor_aliases")
        val SCAN_TEST_ALIASES = stringPreferencesKey("scan_test_aliases")
        val SCAN_OFFLINE_MODE = booleanPreferencesKey("scan_offline_mode")
        val SCAN_MATCH_MODE = stringPreferencesKey("scan_match_mode")
        val SCAN_DIFFERENT_PERSON_PAIRS = stringPreferencesKey("scan_different_person_pairs")
        val USG_COLUMNS_CONFIGURED = booleanPreferencesKey("usg_columns_configured")
        val USG_COL_DIV_1 = floatPreferencesKey("usg_col_div_1")
        val USG_COL_DIV_2 = floatPreferencesKey("usg_col_div_2")
        val USG_COL_DIV_3 = floatPreferencesKey("usg_col_div_3")
        val PATH_COLUMNS_CONFIGURED = booleanPreferencesKey("path_columns_configured")
        val PATH_COL_DIV_1 = floatPreferencesKey("path_col_div_1")
        val PATH_COL_DIV_2 = floatPreferencesKey("path_col_div_2")
        val PATH_COL_DIV_3 = floatPreferencesKey("path_col_div_3")
        val AUTO_MERGE_SAME_PATIENT = booleanPreferencesKey("auto_merge_same_patient")
        val AUTO_NORMALIZE_PROMPT_HANDLED = booleanPreferencesKey("auto_normalize_prompt_handled")
    }

    val preferencesFlow: Flow<AppPreferences> = context.settingsDataStore.data.map { prefs ->
        val usgDivs = ColumnDividers(
            nameEnd = prefs[Keys.USG_COL_DIV_1] ?: ColumnDividers.DEFAULT_USG.nameEnd,
            ageEnd = prefs[Keys.USG_COL_DIV_2] ?: ColumnDividers.DEFAULT_USG.ageEnd,
            doctorEnd = prefs[Keys.USG_COL_DIV_3] ?: ColumnDividers.DEFAULT_USG.doctorEnd
        ).sanitized()
        val pathDivs = ColumnDividers(
            nameEnd = prefs[Keys.PATH_COL_DIV_1] ?: ColumnDividers.DEFAULT_PATHOLOGY.nameEnd,
            ageEnd = prefs[Keys.PATH_COL_DIV_2] ?: ColumnDividers.DEFAULT_PATHOLOGY.ageEnd,
            doctorEnd = prefs[Keys.PATH_COL_DIV_3] ?: ColumnDividers.DEFAULT_PATHOLOGY.doctorEnd
        ).sanitized()

        AppPreferences(
            themeMode = ThemeMode.fromStorage(prefs[Keys.THEME_MODE]),
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            pinSaltBase64 = prefs[Keys.PIN_SALT] ?: "",
            pinHashBase64 = prefs[Keys.PIN_HASH] ?: "",
            securityQuestion = prefs[Keys.SECURITY_QUESTION] ?: "",
            securityAnswerSaltBase64 = prefs[Keys.SECURITY_ANSWER_SALT] ?: "",
            securityAnswerHashBase64 = prefs[Keys.SECURITY_ANSWER_HASH] ?: "",
            backupFolderUri = prefs[Keys.BACKUP_FOLDER_URI] ?: "",
            backupFolderLabel = prefs[Keys.BACKUP_FOLDER_LABEL] ?: "",
            lastBackupEpochMs = prefs[Keys.LAST_BACKUP_MS] ?: 0L,
            lastBackupStatus = prefs[Keys.LAST_BACKUP_STATUS] ?: "",
            standardCatalogSeeded = prefs[Keys.STANDARD_CATALOG_SEEDED] ?: false,
            standardDoctorsSeeded = prefs[Keys.STANDARD_DOCTORS_SEEDED] ?: false,
            autoPayOnEntrySave = prefs[Keys.AUTO_PAY_ON_ENTRY_SAVE] ?: true,
            autoPayMethod = prefs[Keys.AUTO_PAY_METHOD]?.let { raw ->
                runCatching { PaymentMethod.valueOf(raw) }.getOrDefault(PaymentMethod.CASH)
            } ?: PaymentMethod.CASH,
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            geminiModel = prefs[Keys.GEMINI_MODEL]?.takeIf { it.isNotBlank() } ?: AppPreferences.DEFAULT_GEMINI_MODEL,
            geminiFallbackModel = prefs[Keys.GEMINI_FALLBACK_MODEL]?.trim() ?: "",
            scanDraftJson = prefs[Keys.SCAN_DRAFT_JSON] ?: "",
            scanDoctorAliases = ScanDraftCodec.decodeAliases(prefs[Keys.SCAN_DOCTOR_ALIASES]),
            scanTestAliases = ScanDraftCodec.decodeAliases(prefs[Keys.SCAN_TEST_ALIASES]),
            scanOfflineMode = prefs[Keys.SCAN_OFFLINE_MODE] ?: true,
            scanMatchMode = prefs[Keys.SCAN_MATCH_MODE]?.let { raw ->
                runCatching { ScanMatchMode.valueOf(raw) }.getOrDefault(ScanMatchMode.NORMAL)
            } ?: ScanMatchMode.NORMAL,
            scanDifferentPersonPairs = ScanDraftCodec.decodeDifferentPersonPairs(prefs[Keys.SCAN_DIFFERENT_PERSON_PAIRS]),
            usgColumnsConfigured = prefs[Keys.USG_COLUMNS_CONFIGURED] ?: false,
            usgColumnDividers = usgDivs,
            pathologyColumnsConfigured = prefs[Keys.PATH_COLUMNS_CONFIGURED] ?: false,
            pathologyColumnDividers = pathDivs,
            autoMergeSamePatient = prefs[Keys.AUTO_MERGE_SAME_PATIENT] ?: true,
            autoNormalizePromptHandled = prefs[Keys.AUTO_NORMALIZE_PROMPT_HANDLED] ?: false
        )
    }

    suspend fun getSnapshot(): AppPreferences = preferencesFlow.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.storageValue }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun savePinAndSecurityQuestion(
        pinSaltBase64: String,
        pinHashBase64: String,
        securityQuestion: String,
        answerSaltBase64: String,
        answerHashBase64: String
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PIN_SALT] = pinSaltBase64
            prefs[Keys.PIN_HASH] = pinHashBase64
            prefs[Keys.SECURITY_QUESTION] = securityQuestion
            prefs[Keys.SECURITY_ANSWER_SALT] = answerSaltBase64
            prefs[Keys.SECURITY_ANSWER_HASH] = answerHashBase64
            prefs[Keys.APP_LOCK_ENABLED] = true
        }
    }

    suspend fun updatePinOnly(pinSaltBase64: String, pinHashBase64: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PIN_SALT] = pinSaltBase64
            prefs[Keys.PIN_HASH] = pinHashBase64
            prefs[Keys.APP_LOCK_ENABLED] = true
        }
    }

    suspend fun setBackupFolder(uri: String, label: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.BACKUP_FOLDER_URI] = uri
            prefs[Keys.BACKUP_FOLDER_LABEL] = label
        }
    }

    suspend fun recordBackupResult(timestampMs: Long, status: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKUP_MS] = timestampMs
            prefs[Keys.LAST_BACKUP_STATUS] = status
        }
    }

    suspend fun markStandardCatalogSeeded() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.STANDARD_CATALOG_SEEDED] = true
        }
    }

    suspend fun markStandardDoctorsSeeded() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.STANDARD_DOCTORS_SEEDED] = true
        }
    }

    suspend fun setAutoPaySettings(enabled: Boolean, method: PaymentMethod) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_PAY_ON_ENTRY_SAVE] = enabled
            prefs[Keys.AUTO_PAY_METHOD] = method.name
        }
    }

    suspend fun setGeminiSettings(apiKey: String, model: String, fallbackModel: String = "") {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GEMINI_API_KEY] = apiKey.trim()
            prefs[Keys.GEMINI_MODEL] = model.trim().ifBlank { AppPreferences.DEFAULT_GEMINI_MODEL }
            prefs[Keys.GEMINI_FALLBACK_MODEL] = fallbackModel.trim()
        }
    }

    suspend fun setGeminiModel(model: String) {
        val cleaned = model.trim()
        if (cleaned.isEmpty()) return
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.GEMINI_MODEL] = cleaned
        }
    }

    suspend fun saveScanDraft(json: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SCAN_DRAFT_JSON] = json
        }
    }

    suspend fun clearScanDraft() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(Keys.SCAN_DRAFT_JSON)
        }
    }

    suspend fun saveScanDoctorAlias(rawDoctorName: String, doctorIdOrSelf: String) {
        val norm = RegisterMatcher.normalizeToken(RegisterMatcher.stripDoctorPrefix(rawDoctorName))
        val rawNorm = RegisterMatcher.normalizeToken(rawDoctorName)
        val key = norm.ifBlank { rawNorm }
        if (key.isBlank() || doctorIdOrSelf.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = ScanDraftCodec.decodeAliases(prefs[Keys.SCAN_DOCTOR_ALIASES]).toMutableMap()
            current[key] = doctorIdOrSelf
            prefs[Keys.SCAN_DOCTOR_ALIASES] = ScanDraftCodec.encodeAliases(current)
        }
    }

    suspend fun saveScanTestAlias(rawTestName: String, testId: String) {
        val key = RegisterMatcher.normalizeToken(rawTestName)
        if (key.isBlank() || testId.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = ScanDraftCodec.decodeAliases(prefs[Keys.SCAN_TEST_ALIASES]).toMutableMap()
            current[key] = testId
            prefs[Keys.SCAN_TEST_ALIASES] = ScanDraftCodec.encodeAliases(current)
        }
    }

    suspend fun clearScanMemory() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(Keys.SCAN_DOCTOR_ALIASES)
            prefs.remove(Keys.SCAN_TEST_ALIASES)
            prefs.remove(Keys.SCAN_DIFFERENT_PERSON_PAIRS)
        }
    }

    suspend fun setScanMatchMode(mode: ScanMatchMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SCAN_MATCH_MODE] = mode.name
        }
    }

    suspend fun addDifferentPersonPair(pair: DifferentPersonPair) {
        if (pair.pairKey.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val current = ScanDraftCodec.decodeDifferentPersonPairs(prefs[Keys.SCAN_DIFFERENT_PERSON_PAIRS])
                .filterNot { it.pairKey == pair.pairKey }
            prefs[Keys.SCAN_DIFFERENT_PERSON_PAIRS] = ScanDraftCodec.encodeDifferentPersonPairs(current + pair)
        }
    }

    suspend fun removeDifferentPersonPair(pairKey: String) {
        context.settingsDataStore.edit { prefs ->
            val current = ScanDraftCodec.decodeDifferentPersonPairs(prefs[Keys.SCAN_DIFFERENT_PERSON_PAIRS])
                .filterNot { it.pairKey == pairKey }
            prefs[Keys.SCAN_DIFFERENT_PERSON_PAIRS] = ScanDraftCodec.encodeDifferentPersonPairs(current)
        }
    }

    suspend fun clearDifferentPersonPairs() {
        context.settingsDataStore.edit { prefs ->
            prefs.remove(Keys.SCAN_DIFFERENT_PERSON_PAIRS)
        }
    }

    suspend fun setScanOfflineMode(offline: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SCAN_OFFLINE_MODE] = offline
        }
    }

    suspend fun setAutoMergeSamePatient(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_MERGE_SAME_PATIENT] = enabled
        }
    }

    suspend fun setAutoNormalizePromptHandled(handled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_NORMALIZE_PROMPT_HANDLED] = handled
        }
    }

    suspend fun saveScanColumnDividers(pageType: RegisterPageType, dividers: ColumnDividers) {
        val clean = dividers.sanitized()
        context.settingsDataStore.edit { prefs ->
            when (pageType) {
                RegisterPageType.USG -> {
                    prefs[Keys.USG_COLUMNS_CONFIGURED] = true
                    prefs[Keys.USG_COL_DIV_1] = clean.nameEnd
                    prefs[Keys.USG_COL_DIV_2] = clean.ageEnd
                    prefs[Keys.USG_COL_DIV_3] = clean.doctorEnd
                }
                RegisterPageType.PATHOLOGY -> {
                    prefs[Keys.PATH_COLUMNS_CONFIGURED] = true
                    prefs[Keys.PATH_COL_DIV_1] = clean.nameEnd
                    prefs[Keys.PATH_COL_DIV_2] = clean.ageEnd
                    prefs[Keys.PATH_COL_DIV_3] = clean.doctorEnd
                }
            }
        }
    }

    suspend fun resetScanColumnDividers(pageType: RegisterPageType) {
        val def = ColumnDividers.defaultFor(pageType)
        context.settingsDataStore.edit { prefs ->
            when (pageType) {
                RegisterPageType.USG -> {
                    prefs[Keys.USG_COLUMNS_CONFIGURED] = true
                    prefs[Keys.USG_COL_DIV_1] = def.nameEnd
                    prefs[Keys.USG_COL_DIV_2] = def.ageEnd
                    prefs[Keys.USG_COL_DIV_3] = def.doctorEnd
                }
                RegisterPageType.PATHOLOGY -> {
                    prefs[Keys.PATH_COLUMNS_CONFIGURED] = true
                    prefs[Keys.PATH_COL_DIV_1] = def.nameEnd
                    prefs[Keys.PATH_COL_DIV_2] = def.ageEnd
                    prefs[Keys.PATH_COL_DIV_3] = def.doctorEnd
                }
            }
        }
    }
}
