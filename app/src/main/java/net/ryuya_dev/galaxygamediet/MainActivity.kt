package net.ryuya_dev.galaxygamediet

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Galaxy Game Diet のメイン管理画面。
 * 自動ゲーム検知デーモンの状態・ライブ温度/RAM/cgroup/VM 指標を表示し、
 * ゲーム時プロファイルおよび対象ゲーム一覧を管理する。
 */
class MainActivity : AppCompatActivity() {

    private companion object {
        // 画面の再作成時も導入を中断せず、次の状態取得と直列に実行する。
        val executor = Executors.newSingleThreadExecutor()
        const val STATE_AUTO_UPDATE_ATTEMPTED = "autoUpdateAttempted"
    }

    private data class InstalledAppEntry(
        val packageName: String,
        val label: String,
        val isAndroidGame: Boolean,
    )

    private val repository = GameDietRepository()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootView: View
    private lateinit var contentContainer: View
    private lateinit var actionDock: View

    private lateinit var appVersionView: MaterialTextView
    private lateinit var statusCard: MaterialCardView
    private lateinit var statusIcon: ImageView
    private lateinit var statusLabel: MaterialTextView
    private lateinit var refreshButton: MaterialButton
    private lateinit var statusTitle: MaterialTextView
    private lateinit var statusMessage: MaterialTextView
    private lateinit var statusProgress: LinearProgressIndicator
    private lateinit var moduleActionButton: MaterialButton

    private lateinit var metricModule: MaterialTextView
    private lateinit var metricActiveGame: MaterialTextView
    private lateinit var metricMemAvail: MaterialTextView
    private lateinit var metricGpuTemp: MaterialTextView
    private lateinit var metricCgroup: MaterialTextView
    private lateinit var metricVmIo: MaterialTextView

    private lateinit var toggleContainer: LinearLayout
    private lateinit var switchEnabled: MaterialSwitch
    private lateinit var switchCpuFocus: MaterialSwitch
    private lateinit var switchVmIo: MaterialSwitch
    private lateinit var switchTrimCached: MaterialSwitch
    private lateinit var switchDropSlab: MaterialSwitch
    private lateinit var switchThreadBoost: MaterialSwitch

    private lateinit var sysbgChipGroup: ChipGroup
    private lateinit var gameSwapChipGroup: ChipGroup

    private lateinit var gamesSummaryText: MaterialTextView
    private lateinit var manageGamesButton: MaterialButton
    private lateinit var syncGamesButton: MaterialButton

    private lateinit var logText: MaterialTextView
    private lateinit var testEnterButton: MaterialButton
    private lateinit var testExitButton: MaterialButton

    private var currentConfig: GameDietConfig = GameDietConfig.defaults()
    private var lastSnapshot: GameDietRepository.DeviceSnapshot? = null
    private var bindingUi: Boolean = false
    private var busy: Boolean = false
    private var autoUpdateAttempted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        autoUpdateAttempted = savedInstanceState?.getBoolean(STATE_AUTO_UPDATE_ATTEMPTED) ?: false
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        val appearance = addMaterialYouCard(findViewById(R.id.contentContainer))
        appearance.findViewById<MaterialButton>(R.id.openLicenses).setOnClickListener {
            startActivity(Intent(this, LicensesActivity::class.java))
        }
        setupEdgeToEdgeInsets()
        appVersionView.text = "v${BuildConfig.VERSION_NAME}"
        buildToggleRows()
        bindInteractions()
        refreshSnapshot(userTriggered = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_AUTO_UPDATE_ATTEMPTED, autoUpdateAttempted)
        super.onSaveInstanceState(outState)
    }

    private fun bindViews() {
        rootView = findViewById(R.id.root)
        contentContainer = findViewById(R.id.contentContainer)
        actionDock = findViewById(R.id.actionDock)

        appVersionView = findViewById(R.id.appVersion)
        statusCard = findViewById(R.id.statusCard)
        statusIcon = findViewById(R.id.statusIcon)
        statusLabel = findViewById(R.id.statusLabel)
        refreshButton = findViewById(R.id.refreshButton)
        statusTitle = findViewById(R.id.statusTitle)
        statusMessage = findViewById(R.id.statusMessage)
        statusProgress = findViewById(R.id.statusProgress)
        moduleActionButton = findViewById(R.id.moduleActionButton)

        metricModule = findViewById(R.id.metricModule)
        metricActiveGame = findViewById(R.id.metricActiveGame)
        metricMemAvail = findViewById(R.id.metricMemAvail)
        metricGpuTemp = findViewById(R.id.metricGpuTemp)
        metricCgroup = findViewById(R.id.metricCgroup)
        metricVmIo = findViewById(R.id.metricVmIo)

        toggleContainer = findViewById(R.id.toggleContainer)
        sysbgChipGroup = findViewById(R.id.sysbgChipGroup)
        gameSwapChipGroup = findViewById(R.id.gameSwapChipGroup)

        gamesSummaryText = findViewById(R.id.gamesSummaryText)
        manageGamesButton = findViewById(R.id.manageGamesButton)
        syncGamesButton = findViewById(R.id.syncGamesButton)

        logText = findViewById(R.id.logText)
        testEnterButton = findViewById(R.id.testEnterButton)
        testExitButton = findViewById(R.id.testExitButton)
    }

    private fun setupEdgeToEdgeInsets() {
        val baseTop = contentContainer.paddingTop
        val baseBottom = actionDock.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            contentContainer.setPadding(
                contentContainer.paddingLeft,
                baseTop + bars.top,
                contentContainer.paddingRight,
                contentContainer.paddingBottom,
            )
            actionDock.setPadding(
                actionDock.paddingLeft,
                actionDock.paddingTop,
                actionDock.paddingRight,
                baseBottom + bars.bottom,
            )
            insets
        }
    }

    private fun buildToggleRows() {
        toggleContainer.removeAllViews()
        switchEnabled = addToggleRow(R.string.feat_enabled_title, R.string.feat_enabled_desc)
        switchCpuFocus = addToggleRow(R.string.feat_cpu_focus_title, R.string.feat_cpu_focus_desc)
        switchVmIo = addToggleRow(R.string.feat_vm_io_title, R.string.feat_vm_io_desc)
        switchTrimCached =
            addToggleRow(R.string.feat_trim_cached_title, R.string.feat_trim_cached_desc)
        switchDropSlab =
            addToggleRow(R.string.feat_drop_slab_title, R.string.feat_drop_slab_desc)
        switchThreadBoost =
            addToggleRow(R.string.feat_thread_boost_title, R.string.feat_thread_boost_desc)
    }

    private fun addToggleRow(titleRes: Int, descRes: Int): MaterialSwitch {
        val row = LayoutInflater.from(this).inflate(R.layout.item_toggle_row, toggleContainer, false)
        val titleView: MaterialTextView = row.findViewById(R.id.rowTitle)
        val descView: MaterialTextView = row.findViewById(R.id.rowDesc)
        val toggle: MaterialSwitch = row.findViewById(R.id.rowSwitch)

        titleView.setText(titleRes)
        descView.setText(descRes)
        row.setOnClickListener {
            if (toggle.isEnabled) toggle.toggle()
        }
        toggleContainer.addView(row)
        return toggle
    }

    private fun bindInteractions() {
        refreshButton.setOnClickListener { refreshSnapshot(userTriggered = true) }

        switchEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.enabled) return@setOnCheckedChangeListener
            updateConfig(currentConfig.copy(enabled = isChecked))
        }
        switchCpuFocus.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.cpuFocus) return@setOnCheckedChangeListener
            updateConfig(currentConfig.copy(cpuFocus = isChecked))
        }
        switchVmIo.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.vmIoTune) return@setOnCheckedChangeListener
            updateConfig(currentConfig.copy(vmIoTune = isChecked))
        }
        switchTrimCached.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.trimCachedOnEnter) {
                return@setOnCheckedChangeListener
            }
            updateConfig(currentConfig.copy(trimCachedOnEnter = isChecked))
        }
        switchDropSlab.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.dropSlabOnEnter) {
                return@setOnCheckedChangeListener
            }
            updateConfig(currentConfig.copy(dropSlabOnEnter = isChecked))
        }
        switchThreadBoost.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.threadBoost) {
                return@setOnCheckedChangeListener
            }
            updateConfig(currentConfig.copy(threadBoost = isChecked))
        }

        sysbgChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value =
                when (checkedIds.first()) {
                    R.id.chipSysbg25 -> "25"
                    R.id.chipSysbg35 -> "35"
                    R.id.chipSysbg50 -> "50"
                    R.id.chipSysbgMax -> "max"
                    else -> return@setOnCheckedStateChangeListener
                }
            if (value != currentConfig.sysbgUclampMax) {
                updateConfig(currentConfig.copy(sysbgUclampMax = value))
            }
        }

        gameSwapChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value =
                when (checkedIds.first()) {
                    R.id.chipGameSwap10 -> 10
                    R.id.chipGameSwap15 -> 15
                    R.id.chipGameSwap20 -> 20
                    else -> return@setOnCheckedStateChangeListener
                }
            if (value != currentConfig.gameSwappiness) {
                updateConfig(currentConfig.copy(gameSwappiness = value))
            }
        }

        manageGamesButton.setOnClickListener { openManageGamesDialog() }
        syncGamesButton.setOnClickListener { runSyncGames() }
        testEnterButton.setOnClickListener { runManualEnter() }
        testExitButton.setOnClickListener { runManualExit() }
    }

    private fun refreshSnapshot(userTriggered: Boolean) {
        if (busy) return
        setBusy(
            isBusy = true,
            tempTitle = getString(R.string.status_loading_title),
            tempMsg = getString(R.string.status_loading_msg),
        )
        executor.execute {
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (!autoUpdateAttempted && moduleAction(snapshot) == BundledModuleAction.UPDATE) {
                    autoUpdateAttempted = true
                    runInstallOrUpdateModule(isUpdate = true)
                } else if (userTriggered && snapshot.hasRoot) {
                    showSnack(getString(R.string.msg_applied))
                }
            }
        }
    }

    private fun moduleAction(snapshot: GameDietRepository.DeviceSnapshot): BundledModuleAction =
        determineBundledModuleAction(snapshot, BuildConfig.BUNDLED_MODULE_VERSION_CODE)

    private fun runInstallOrUpdateModule(isUpdate: Boolean) {
        val previous = lastSnapshot ?: return
        if (busy) return
        val version = BuildConfig.BUNDLED_MODULE_VERSION_NAME
        val progress = if (isUpdate) R.string.status_module_updating else R.string.status_module_installing
        setBusy(isBusy = true, tempTitle = getString(progress, version), tempMsg = "")
        moduleActionButton.visibility = View.GONE
        executor.execute {
            val result = repository.installBundledModule(applicationContext)
            // 失敗時は直前の状態を維持し、手動で再試行できるようにする。
            val snapshot = if (result.isSuccess) repository.loadSnapshot() else previous
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    val message = if (isUpdate) R.string.msg_module_updated else R.string.msg_module_installed
                    showSnack(getString(message, version))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary().substringAfterLast('\n')))
                }
            }
        }
    }

    private fun updateConfig(updated: GameDietConfig) {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val result = repository.saveAndReload(updated)
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showSnack(getString(R.string.msg_applied))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun runSyncGames() {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val detected = queryInstalledUserApps().filter { it.isAndroidGame }.map { it.packageName }
            val result = repository.syncAutoGames(detected)
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showSnack(getString(R.string.msg_games_synced, snapshot.autoGames.size))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun openManageGamesDialog() {
        val snap = lastSnapshot ?: return
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.status_loading_msg))
        executor.execute {
            val apps = queryInstalledUserApps()
            val effectiveTargetSet = (snap.autoGames + snap.includeGames) - snap.excludeGames
            val sorted =
                apps.sortedWith(
                    compareByDescending<InstalledAppEntry> { it.packageName in effectiveTargetSet }
                        .thenByDescending { it.isAndroidGame }
                        .thenBy { it.label.lowercase(Locale.getDefault()) },
                )
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                setBusy(isBusy = false)
                renderSnapshot(snap)
                if (sorted.isEmpty()) {
                    showSnack(getString(R.string.dialog_no_apps))
                    return@post
                }
                val labels =
                    sorted
                        .map { entry ->
                            val tag = if (entry.isAndroidGame) " [Game]" else ""
                            "${entry.label}$tag\n${entry.packageName}"
                        }
                        .toTypedArray()
                val checked =
                    BooleanArray(sorted.size) { idx ->
                        sorted[idx].packageName in effectiveTargetSet
                    }
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_games_title)
                    .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .setPositiveButton(R.string.dialog_save) { _, _ ->
                        val detectedGames = sorted.filter { it.isAndroidGame }.map { it.packageName }.toSet()
                        val autoSet = snap.autoGames + detectedGames
                        val newInclude = LinkedHashSet<String>()
                        val newExclude = LinkedHashSet<String>()
                        for (i in sorted.indices) {
                            val pkg = sorted[i].packageName
                            if (checked[i]) {
                                if (pkg !in autoSet) newInclude.add(pkg)
                            } else {
                                if (pkg in autoSet) newExclude.add(pkg)
                            }
                        }
                        saveGameLists(detectedGames, newInclude, newExclude)
                    }
                    .show()
            }
        }
    }

    private fun saveGameLists(
        detectedGames: Set<String>,
        includeGames: Set<String>,
        excludeGames: Set<String>,
    ) {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val result = repository.saveGameLists(detectedGames, includeGames, excludeGames)
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showSnack(getString(R.string.msg_games_saved))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun runManualEnter() {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val result = repository.enterManualBoost()
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showSnack(getString(R.string.msg_boost_entered))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun runManualExit() {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val result = repository.exitToBaseline()
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastSnapshot = snapshot
                currentConfig = snapshot.config
                setBusy(isBusy = false)
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showSnack(getString(R.string.msg_boost_exited))
                } else {
                    showSnack(getString(R.string.msg_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun queryInstalledUserApps(): List<InstalledAppEntry> {
        val pm = packageManager
        val list = pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
        val results = ArrayList<InstalledAppEntry>()
        for (info in list) {
            if (info.packageName == packageName) continue
            val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isGame = info.category == ApplicationInfo.CATEGORY_GAME
            if (isSystem && !isGame) continue
            val label = pm.getApplicationLabel(info).toString().ifBlank { info.packageName }
            results.add(InstalledAppEntry(info.packageName, label, isGame))
        }
        return results
    }

    private fun setBusy(isBusy: Boolean, tempTitle: String? = null, tempMsg: String? = null) {
        busy = isBusy
        statusProgress.visibility = if (isBusy) View.VISIBLE else View.GONE
        tempTitle?.let { statusTitle.text = it }
        tempMsg?.let { statusMessage.text = it }
        refreshButton.isEnabled = !isBusy
        moduleActionButton.isEnabled = !isBusy
        updateControlsEnabled()
    }

    private fun renderSnapshot(snapshot: GameDietRepository.DeviceSnapshot) {
        when {
            !snapshot.hasRoot -> {
                applyStatusCardTone(
                    MaterialR.attr.colorErrorContainer,
                    MaterialR.attr.colorOnErrorContainer,
                    R.drawable.ic_error,
                )
                statusTitle.setText(R.string.status_no_root_title)
                statusMessage.setText(R.string.status_no_root_msg)
            }
            !snapshot.moduleInstalled -> {
                applyStatusCardTone(
                    MaterialR.attr.colorTertiaryContainer,
                    MaterialR.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_no_module_title)
                statusMessage.setText(R.string.status_no_module_msg)
            }
            snapshot.moduleDisabled -> {
                applyStatusCardTone(
                    MaterialR.attr.colorTertiaryContainer,
                    MaterialR.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_disabled_title)
                statusMessage.setText(R.string.status_disabled_msg)
            }
            snapshot.activeGame.isNotEmpty() -> {
                applyStatusCardTone(
                    MaterialR.attr.colorPrimaryContainer,
                    MaterialR.attr.colorOnPrimaryContainer,
                    R.drawable.ic_bolt,
                )
                statusTitle.setText(R.string.status_boost_active_title)
                statusMessage.text = getString(R.string.status_boost_active_msg, snapshot.activeGame)
            }
            !snapshot.config.enabled -> {
                applyStatusCardTone(
                    MaterialR.attr.colorSecondaryContainer,
                    MaterialR.attr.colorOnSecondaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_paused_title)
                statusMessage.setText(R.string.status_paused_msg)
            }
            else -> {
                applyStatusCardTone(
                    MaterialR.attr.colorPrimaryContainer,
                    MaterialR.attr.colorOnPrimaryContainer,
                    R.drawable.ic_check_circle,
                )
                statusTitle.setText(R.string.status_standby_title)
                statusMessage.setText(R.string.status_standby_msg)
            }
        }

        val action = moduleAction(snapshot)
        moduleActionButton.visibility = if (action == BundledModuleAction.NONE) View.GONE else View.VISIBLE
        if (action != BundledModuleAction.NONE) {
            val isUpdate = action == BundledModuleAction.UPDATE
            val label = if (isUpdate) R.string.btn_module_update else R.string.btn_module_install
            moduleActionButton.text = getString(label, BuildConfig.BUNDLED_MODULE_VERSION_NAME)
            moduleActionButton.setOnClickListener { runInstallOrUpdateModule(isUpdate) }
        }

        renderMetrics(snapshot)
        renderControls(snapshot)
        gamesSummaryText.text =
            getString(
                R.string.games_summary,
                snapshot.autoGames.size,
                snapshot.includeGames.size,
                snapshot.excludeGames.size,
            )
        logText.text = snapshot.lastEventLog.ifEmpty { getString(R.string.log_empty) }
        updateControlsEnabled()
    }

    private fun renderMetrics(snapshot: GameDietRepository.DeviceSnapshot) {
        val unknown = getString(R.string.value_unknown)
        if (!snapshot.hasRoot) {
            metricModule.text = unknown
            metricActiveGame.text = unknown
            metricMemAvail.text = unknown
            metricGpuTemp.text = unknown
            metricCgroup.text = unknown
            metricVmIo.text = unknown
            return
        }

        metricModule.text =
            when {
                !snapshot.moduleInstalled -> getString(R.string.value_not_installed)
                snapshot.moduleDisabled -> getString(R.string.value_disabled)
                else -> {
                    // 更新待ちディレクトリからも即時起動できるため、実際の稼働状態を表示する。
                    val ver = snapshot.moduleVersion.ifEmpty { unknown }
                    val daemonText =
                        getString(
                            if (snapshot.daemonRunning) R.string.daemon_running
                            else R.string.daemon_stopped,
                        )
                    "$ver · $daemonText"
                }
            }

        metricActiveGame.text =
            snapshot.activeGame.ifEmpty { getString(R.string.value_standby) }

        if (snapshot.memAvailableKb > 0L) {
            val availGb = snapshot.memAvailableKb / (1024.0 * 1024.0)
            val slabMb = snapshot.slabKb / 1024L
            metricMemAvail.text = String.format(Locale.US, "%.2f GB / %d MB", availGb, slabMb)
        } else {
            metricMemAvail.text = unknown
        }

        val gpuMhz = snapshot.gpuClockHz / 1_000_000L
        val gpuC = snapshot.gpuTempMilliC / 1000.0
        val cpuC = snapshot.cpuTempMilliC / 1000.0
        metricGpuTemp.text =
            if (gpuMhz > 0L || snapshot.gpuTempMilliC > 0 || snapshot.cpuTempMilliC > 0) {
                String.format(Locale.US, "%d MHz / %.1f°C / %.1f°C", gpuMhz, gpuC, cpuC)
            } else {
                unknown
            }

        val lat = snapshot.liveTopAppLat.ifEmpty { unknown }
        val sysbg = snapshot.liveSysbgMax.ifEmpty { unknown }
        val rest = snapshot.liveRestrictedCpus.ifEmpty { unknown }
        metricCgroup.text = "$lat / $sysbg / $rest"

        metricVmIo.text =
            if (
                snapshot.liveSwappiness >= 0 &&
                snapshot.liveStatInterval >= 0 &&
                snapshot.liveReadAheadKb >= 0
            ) {
                String.format(
                    Locale.US,
                    "%d / %ds / %d KB",
                    snapshot.liveSwappiness,
                    snapshot.liveStatInterval,
                    snapshot.liveReadAheadKb,
                )
            } else {
                unknown
            }
    }

    private fun renderControls(snapshot: GameDietRepository.DeviceSnapshot) {
        bindingUi = true
        try {
            val cfg = snapshot.config
            switchEnabled.isChecked = cfg.enabled
            switchCpuFocus.isChecked = cfg.cpuFocus
            switchVmIo.isChecked = cfg.vmIoTune
            switchTrimCached.isChecked = cfg.trimCachedOnEnter
            switchDropSlab.isChecked = cfg.dropSlabOnEnter
            switchThreadBoost.isChecked = cfg.threadBoost

            val sysbgId =
                when (cfg.sysbgUclampMax) {
                    "25" -> R.id.chipSysbg25
                    "35" -> R.id.chipSysbg35
                    "50" -> R.id.chipSysbg50
                    "max" -> R.id.chipSysbgMax
                    else -> View.NO_ID
                }
            if (sysbgId != View.NO_ID) sysbgChipGroup.check(sysbgId) else sysbgChipGroup.clearCheck()

            val swapId =
                when (cfg.gameSwappiness) {
                    10 -> R.id.chipGameSwap10
                    15 -> R.id.chipGameSwap15
                    20 -> R.id.chipGameSwap20
                    else -> View.NO_ID
                }
            if (swapId != View.NO_ID) gameSwapChipGroup.check(swapId) else gameSwapChipGroup.clearCheck()
        } finally {
            bindingUi = false
        }
    }

    private fun updateControlsEnabled() {
        val snap = lastSnapshot
        val ready = !busy && snap != null && snap.hasRoot && snap.moduleInstalled && !snap.moduleDisabled

        switchEnabled.isEnabled = ready
        switchCpuFocus.isEnabled = ready
        switchVmIo.isEnabled = ready
        switchTrimCached.isEnabled = ready
        switchDropSlab.isEnabled = ready
        switchThreadBoost.isEnabled = ready

        setChipGroupEnabled(sysbgChipGroup, ready)
        setChipGroupEnabled(gameSwapChipGroup, ready)

        manageGamesButton.isEnabled = ready
        syncGamesButton.isEnabled = ready
        testEnterButton.isEnabled = ready
        testExitButton.isEnabled = ready
    }

    private fun setChipGroupEnabled(group: ChipGroup, enabled: Boolean) {
        for (i in 0 until group.childCount) {
            group.getChildAt(i).isEnabled = enabled
        }
    }

    private fun applyStatusCardTone(bgAttr: Int, fgAttr: Int, iconRes: Int) {
        val bgColor = resolveThemeColor(bgAttr)
        val fgColor = resolveThemeColor(fgAttr)
        statusCard.setCardBackgroundColor(bgColor)
        statusIcon.setImageResource(iconRes)
        statusIcon.imageTintList = ColorStateList.valueOf(fgColor)
        statusLabel.setTextColor(fgColor)
        statusTitle.setTextColor(fgColor)
        statusMessage.setTextColor(fgColor)
        refreshButton.setTextColor(fgColor)
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attrRes, tv, true)
        return tv.data
    }

    private fun showSnack(text: String) {
        Snackbar.make(rootView, text, Snackbar.LENGTH_SHORT)
            .setAnchorView(actionDock)
            .show()
    }
}
