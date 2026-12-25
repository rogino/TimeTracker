package com.rioogino.timetracker

import android.app.UiModeManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.rioogino.timetracker.components.EditEntryPage
import com.rioogino.timetracker.components.LoginView
import com.rioogino.timetracker.components.PresetsPage
import com.rioogino.timetracker.components.ProjectsAndTagsPage
import com.rioogino.timetracker.components.SwitchEntrySheet
import com.rioogino.timetracker.components.TimeEntryListPage
import com.rioogino.timetracker.components.UndeletedOriginalDialog
import com.rioogino.timetracker.components.presetName
import com.rioogino.timetracker.model.Preset
import com.rioogino.timetracker.model.TimeEntry
import com.rioogino.timetracker.model.TogglJson
import com.rioogino.timetracker.model.suggestPresets
import com.rioogino.timetracker.ui.theme.AppTheme
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.ZoneId

// https://developer.android.com/studio/write/java8-support-table

val timeTrackerPreferencesFileName = "main"

class PreferenceWrapper(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(EncryptedPreferences.openOrReset(context, timeTrackerPreferencesFileName))

    private val API_KEY = "API_KEY"
    private val WORKSPACE_ID = "WORKSPACE_ID"
    private val THEME = "COLOR_THEME"
    private val PRESETS = "PRESETS"
    private val HIDDEN_TAGS = "HIDDEN_TAGS"

    fun initApiRequest(apiRequest: ApiRequest) {
        val key = preferences.getString(API_KEY, null)
        val workspaceId = preferences.getInt(WORKSPACE_ID, -1)
        if (key != null && workspaceId > 0) {
            apiRequest.apiKey = key
            apiRequest.defaultWorkspaceId = workspaceId
        }
    }

    fun isDarkMode(): Boolean? {
        val theme = preferences.getString(THEME, null)
        if (theme == "dark") {
            return true
        } else if (theme == "light") {
            return false
        }
        return null
    }

    fun setTheme(isDarkMode: Boolean?) {
        with(preferences.edit()) {
            if (isDarkMode == true) {
                putString(THEME, "dark")
            } else if (isDarkMode == false) {
                putString(THEME, "light")
            } else {
                remove(THEME)
            }
            apply()
        }
    }


    fun saveCredentials(apiToken: String, workspaceId: Int) {
        with(preferences.edit()) {
            putString(API_KEY, apiToken)
            putInt(WORKSPACE_ID, workspaceId)
            apply()
        }
    }

    /// Presets refer to projects, so each workspace has its own. They are kept when logging out,
    /// as that is also how to use a new API token
    fun getPresets(workspaceId: Int): List<Preset> =
        preferences.getString("${PRESETS}_$workspaceId", null)?.let(TogglJson::parsePresets).orEmpty()

    fun setPresets(workspaceId: Int, presets: List<Preset>) {
        preferences.edit().putString("${PRESETS}_$workspaceId", TogglJson.presetsToJson(presets)).apply()
    }

    fun getHiddenTags(workspaceId: Int): Set<String> =
        preferences.getStringSet("${HIDDEN_TAGS}_$workspaceId", null)?.toSet().orEmpty()

    fun setHiddenTags(workspaceId: Int, tags: Set<String>) {
        preferences.edit().putStringSet("${HIDDEN_TAGS}_$workspaceId", tags).apply()
    }

    fun clearCredentials() {
        with(preferences.edit()) {
            remove(API_KEY)
            remove(WORKSPACE_ID)
            apply()
        }
    }
}

private object EncryptedPreferences {
    fun openOrReset(context: Context, fileName: String): SharedPreferences = try {
        open(context, fileName)
    } catch (err: GeneralSecurityException) {
        reset(context, fileName, err)
    } catch (err: IOException) {
        reset(context, fileName, err)
    }

    private fun open(context: Context, fileName: String): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            fileName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /// The file can't be decrypted, such as when it was restored from another device.
    /// Start again, as otherwise the app would crash whenever it is opened
    private fun reset(context: Context, fileName: String, err: Exception): SharedPreferences {
        Log.e("PreferenceWrapper", "Could not read preferences, so clearing them", err)
        context.getSharedPreferences(fileName, Context.MODE_PRIVATE).edit().clear().commit()
        return open(context, fileName)
    }
}

/// The defaults of `enableEdgeToEdge`, for navigation bars with buttons
private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

class MainActivity : ComponentActivity() {
    private val vm: TimeTrackerViewModel by viewModels()
    private lateinit var handler: Handler
    private lateinit var updateTask: Runnable
    private var now = mutableStateOf(Instant.now())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.restoreDraft(savedInstanceState)

        val isDarkMode = mutableStateOf(vm.preferences.isDarkMode())
        setStartupTheme(isDarkMode.value)

        handler = Handler(Looper.getMainLooper())
        updateTask = Runnable {
            now.value = Instant.now()
            handler.postDelayed(updateTask, 1000)
        }

        val startDestination = if (vm.apiRequest.authenticated) "entries" else "login"

        enableEdgeToEdge()

        setContent {
            val navController = rememberNavController()

            fun edit(entry: TimeEntry) {
                vm.startEditing(entry)
                navController.navigate("edit_entry") { launchSingleTop = true }
            }

            fun closeEditPage() {
                vm.stopEditing()
                navController.popBackStack("entries", inclusive = false)
            }

            fun openLists() = navController.navigate("projects_and_tags") { launchSingleTop = true }

            val recommendedPadding = PaddingValues(horizontal = 16.dp, top = 8.dp)
            val useDarkTheme = isDarkMode.value ?: isSystemInDarkTheme()
            // By default, the icons in the system bars follow the system's theme rather than the app's
            LaunchedEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { useDarkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { useDarkTheme }
                )
            }
            AppTheme(useDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NavHost(navController, startDestination = startDestination) {
                        composable("login") {
                            LoginView(
                                apiRequest = vm.apiRequest,
                                context = applicationContext,
                                contentPadding = recommendedPadding
                            ) {
                                vm.onLogin(it)
                                navController.navigate("entries") {
                                    popUpTo("login") { inclusive = true }
                                }
                            }
                        }
                        composable("entries") {
                            LaunchedEffect(vm.canReopenFailedEdit) {
                                if (vm.canReopenFailedEdit) {
                                    vm.reopenFailedEdit()
                                    navController.navigate("edit_entry") { launchSingleTop = true }
                                }
                            }
                            vm.undeletedOriginal?.let {
                                UndeletedOriginalDialog(
                                    original = it,
                                    delete = vm::deleteUndeletedOriginal,
                                    keep = vm::keepUndeletedOriginal
                                )
                            }
                            val switchingTo = vm.switchingTo
                            val running = vm.model.currentEntry
                            if (switchingTo != null && running != null) {
                                SwitchEntrySheet(
                                    running = running,
                                    runningName = presetName(Preset(running), vm.model.projects),
                                    newName = presetName(switchingTo, vm.model.projects),
                                    now = now,
                                    zoneId = ZoneId.systemDefault(),
                                    switchAt = { vm.switchTo(switchingTo, it) },
                                    changeRunning = { vm.changeRunningEntryTo(switchingTo) },
                                    cancel = vm::cancelSwitching
                                )
                            }
                            // It may have been stopped elsewhere
                            LaunchedEffect(running == null) { if (running == null) vm.cancelSwitching() }
                            TimeEntryListPage(
                                model = vm.model,
                                presets = vm.presets,
                                now = now,
                                isRestoringCache = vm.isRestoringCache,
                                isRefreshing = vm.isRefreshing,
                                isUpdatingEntry = vm.isUpdatingEntry,
                                startingEntry = vm.startingEntry,
                                isLoadingOlder = vm.isLoadingOlder,
                                canLoadOlder = vm.canLoadOlder,
                                loadingOlderFailed = vm.loadingOlderFailed,
                                message = vm.message,
                                dismissMessage = vm::dismissMessage,
                                refresh = { vm.refresh(includeProjects = true) },
                                loadOlder = vm::loadOlder,
                                editEntry = ::edit,
                                stopEntry = vm::stopEntry,
                                start = vm::requestStart,
                                fillIn = { preset, fromLastStop -> edit(vm.newEntry(preset, fromLastStop)) },
                                continueEntry = vm::continueEntry,
                                arrangePresets = { navController.navigate("presets") { launchSingleTop = true } },
                                openLists = ::openLists,
                                logout = {
                                    vm.logout()
                                    navController.navigate("login") {
                                        popUpTo("entries") { inclusive = true }
                                    }
                                },
                                isDarkMode = isDarkMode.value,
                                setTheme = {
                                    isDarkMode.value = it
                                    vm.preferences.setTheme(it)
                                    setStartupTheme(it)
                                }
                            )
                        }
                        composable("edit_entry") {
                            LaunchedEffect(vm.isEditFinished) {
                                if (vm.isEditFinished) closeEditPage()
                            }
                            EditEntryPage(
                                model = vm.model,
                                presets = vm.presets,
                                hiddenTags = vm.hiddenTags,
                                now = now,
                                isSaving = vm.isSaving,
                                save = vm::saveEditedEntry,
                                stopEntry = vm::stopEditedEntry,
                                startAgain = {
                                    val preset = Preset(vm.model.currentlyEditedEntry.toTimeEntry())
                                    closeEditPage()
                                    vm.requestStart(preset)
                                },
                                deleteEntry = vm::deleteEditedEntry,
                                addPreset = { vm.addPreset(it) },
                                removePreset = { vm.removePreset(it) },
                                openLists = ::openLists,
                                goBack = ::closeEditPage
                            )
                        }
                        composable("presets") {
                            PresetsPage(
                                presets = vm.presets,
                                suggestions = suggestPresets(vm.model.timeEntries, vm.presets),
                                projects = vm.model.projects,
                                message = vm.message,
                                dismissMessage = vm::dismissMessage,
                                add = { vm.addPreset(it) },
                                remove = { vm.removePreset(it, offerUndo = true) },
                                move = vm::movePreset,
                                goBack = { navController.popBackStack("entries", inclusive = false) }
                            )
                        }
                        composable("projects_and_tags") {
                            ProjectsAndTagsPage(
                                projects = vm.model.projects,
                                tags = vm.model.tags,
                                hiddenTags = vm.hiddenTags,
                                updatingProjects = vm.updatingProjects,
                                setProjectActive = vm::setProjectActive,
                                setTagHidden = vm::setTagHidden,
                                goBack = { navController.popBackStack("projects_and_tags", inclusive = true) }
                            )
                        }
                    }
                }
            }
        }
    }

    /// The startup screen is shown by the system, which otherwise uses its own theme
    private fun setStartupTheme(isDarkMode: Boolean?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (isDarkMode) {
                true -> UiModeManager.MODE_NIGHT_YES
                false -> UiModeManager.MODE_NIGHT_NO
                null -> UiModeManager.MODE_NIGHT_AUTO
            }
        )
    }

    override fun onRestart() {
        super.onRestart()
        // Undoing something from a while ago is probably a mistake
        vm.message?.let(vm::dismissMessage)
    }

    override fun onStart() {
        super.onStart()
        handler.post(updateTask)
        vm.refreshIfStale()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        vm.saveDraft(outState)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(updateTask)
        vm.saveCache()
    }
}
