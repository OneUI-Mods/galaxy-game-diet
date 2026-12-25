package net.ryuya_dev.galaxygamediet

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** 導入・設定変更と、その直後の読み取りをプロセス内で直列化する。 */
private object GameDietTasks {
    val executor = Executors.newSingleThreadExecutor()
    val repository = GameDietRepository()
}

internal data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val isAndroidGame: Boolean,
)

internal data class GameEditor(
    val apps: List<InstalledAppEntry>,
    val autoSet: Set<String>,
    val selected: Set<String>,
) {
    companion object {
        fun create(
            snapshot: GameDietRepository.DeviceSnapshot,
            entries: List<InstalledAppEntry>,
        ): GameEditor {
            val autoSet = snapshot.autoGames + entries.filter { it.isAndroidGame }.map { it.packageName }
            val selected = (autoSet + snapshot.includeGames) - snapshot.excludeGames
            val sorted = entries.sortedWith(
                compareByDescending<InstalledAppEntry> { it.packageName in selected }
                    .thenByDescending { it.isAndroidGame }
                    .thenBy { it.label.lowercase(Locale.getDefault()) },
            )
            return GameEditor(sorted, autoSet, selected)
        }
    }
}

/** 再生成中も一つの画面状態を保持し、処理待ちのキューに画面を渡さない。 */
class GameDietViewModel(application: Application) : AndroidViewModel(application) {
    internal class ScreenState(
        val snapshot: GameDietRepository.DeviceSnapshot? = null,
        val busyMessage: Int? = null,
        val busyTitle: Int? = null,
        var message: String? = null,
        var editor: GameEditor? = null,
    )

    private val app = application
    private val repository = GameDietTasks.repository
    private val current = MutableLiveData<ScreenState>()
    internal val state: LiveData<ScreenState> = current
    private var readTask: Future<*>? = null

    private fun submit(
        busyMessage: Int = R.string.msg_applying,
        busyTitle: Int? = null,
        readOnly: Boolean = false,
        work: () -> ScreenState,
    ) {
        val previous = current.value
        if (previous?.busyMessage != null) return
        current.value = ScreenState(previous?.snapshot, busyMessage, busyTitle)
        val task = GameDietTasks.executor.submit {
            val next = try {
                work()
            } catch (error: RuntimeException) {
                ScreenState(
                    previous?.snapshot ?: GameDietRepository.DeviceSnapshot.noRoot(),
                    message = app.getString(R.string.msg_failed, error.message ?: error.javaClass.simpleName),
                )
            }
            current.postValue(next)
        }
        readTask = if (readOnly) task else null
    }

    override fun onCleared() {
        // 読み取り待ちだけを取り消し、開始した導入や書き込みは最後まで実行する。
        readTask?.cancel(false)
        super.onCleared()
    }

    fun refresh() {
        submit(R.string.status_loading_msg, R.string.status_loading_title, readOnly = true) {
            ScreenState(repository.loadSnapshot())
        }
    }

    private fun perform(
        success: Int,
        title: Int? = null,
        operation: () -> RootShell.Result,
    ) {
        submit(busyTitle = title) {
            val result = operation()
            val snapshot = repository.loadSnapshot()
            val message = when {
                !result.isSuccess -> {
                    val detail = result.errorSummary().substringAfterLast('\n')
                    if (detail == "GGD_RESTORE_FAILED") app.getString(R.string.status_restore_msg)
                    else app.getString(R.string.msg_failed, detail)
                }
                success == R.string.msg_games_synced -> app.getString(success, snapshot.autoGames.size)
                success == R.string.msg_module_installed || success == R.string.msg_module_updated ->
                    app.getString(success, BuildConfig.BUNDLED_MODULE_VERSION_NAME)
                else -> app.getString(success)
            }
            ScreenState(snapshot, message = message)
        }
    }

    fun runModuleAction(action: BundledModuleAction) {
        when (action) {
            BundledModuleAction.INSTALL ->
                perform(R.string.msg_module_installed, R.string.status_module_installing) {
                    repository.installBundledModule(app)
                }
            BundledModuleAction.UPDATE ->
                perform(R.string.msg_module_updated, R.string.status_module_updating) {
                    repository.installBundledModule(app)
                }
            BundledModuleAction.RESTART ->
                perform(R.string.msg_daemon_restarted, operation = repository::restartDaemon)
            BundledModuleAction.NONE -> Unit
        }
    }

    fun updateConfig(config: GameDietConfig) =
        perform(R.string.msg_applied) { repository.saveAndReload(config) }

    fun syncGames() =
        perform(R.string.msg_games_synced) { repository.syncAutoGames(queryGamePackages()) }

    fun enterManual() = perform(R.string.msg_boost_entered, operation = repository::enterManualBoost)

    fun exitManual() = perform(R.string.msg_boost_exited, operation = repository::exitToBaseline)

    internal fun saveGames(editor: GameEditor, checked: BooleanArray) {
        val selected = editor.apps.indices.filter { checked[it] }.map { editor.apps[it].packageName }.toSet()
        val visible = editor.apps.map { it.packageName }.toSet()
        val snapshot = current.value?.snapshot ?: return
        val include = (snapshot.includeGames - visible) + (selected - editor.autoSet)
        val exclude = (snapshot.excludeGames - visible) + ((editor.autoSet intersect visible) - selected)
        perform(R.string.msg_games_saved) {
            repository.saveGameLists(editor.autoSet, include, exclude)
        }
    }

    private fun installedApps(): List<ApplicationInfo> =
        app.packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))

    /** 同期ではゲーム以外のアプリを先に除外し、表示名を読み込まない。 */
    private fun queryGamePackages(): List<String> =
        installedApps().asSequence()
            .filter { it.category == ApplicationInfo.CATEGORY_GAME && it.packageName != app.packageName }
            .map { it.packageName }
            .toList()

    fun prepareEditor() {
        val snapshot = current.value?.snapshot ?: return
        submit(R.string.status_loading_msg, readOnly = true) {
            val known = snapshot.autoGames + snapshot.includeGames + snapshot.excludeGames
            val entries = installedApps().mapNotNull { info ->
                val name = info.packageName
                val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (name == app.packageName || (system && !isGame && name !in known)) return@mapNotNull null
                val label = app.packageManager.getApplicationLabel(info).toString().ifBlank { name }
                InstalledAppEntry(name, label, isGame)
            }
            ScreenState(snapshot, editor = GameEditor.create(snapshot, entries))
        }
    }
}
