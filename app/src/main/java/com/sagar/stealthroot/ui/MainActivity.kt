package com.sagar.stealthroot.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sagar.stealthroot.R
import com.sagar.stealthroot.config.AppOverride
import com.sagar.stealthroot.config.HiderConfig
import com.sagar.stealthroot.config.Prefs
import com.sagar.stealthroot.databinding.ActivityMainBinding
import com.sagar.stealthroot.databinding.ItemHiddenEntryBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var config = HiderConfig()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        config = Prefs.load(this)
        renderAll()
        registerLiveStatus()

        binding.masterSwitch.setOnCheckedChangeListener { _, checked -> update { it.copy(masterEnabled = checked) } }
        binding.switchSuBinaries.setOnCheckedChangeListener { _, checked -> update { it.copy(hideSuBinaries = checked) } }
        binding.switchRootApps.setOnCheckedChangeListener { _, checked -> update { it.copy(hideRootApps = checked) } }
        binding.switchBuildTags.setOnCheckedChangeListener { _, checked -> update { it.copy(patchBuildTags = checked) } }
        binding.switchMounts.setOnCheckedChangeListener { _, checked -> update { it.copy(filterMounts = checked) } }
        binding.switchMapsEntries.setOnCheckedChangeListener { _, checked -> update { it.copy(hideMapsEntries = checked) } }
        binding.switchNativeMount.setOnCheckedChangeListener { _, checked -> update { it.copy(nativeMountHiding = checked) } }

        binding.switchRecovery.setOnCheckedChangeListener { _, checked -> update { it.copy(hideRecoveryPaths = checked) } }
        binding.switchSdcardNonStd.setOnCheckedChangeListener { _, checked -> update { it.copy(hideNonStandardSdcard = checked) } }
        binding.switchAndroidNonStd.setOnCheckedChangeListener { _, checked ->
            update { it.copy(hideNonStandardAndroidSubfolders = checked) }
        }
        binding.switchLocalTmp.setOnCheckedChangeListener { _, checked -> update { it.copy(hideLocalTmp = checked) } }
        binding.switchPty.setOnCheckedChangeListener { _, checked -> update { it.copy(hidePty = checked) } }

        binding.addPackageButton.setOnClickListener { addPackage() }
        binding.addPathButton.setOnClickListener { addPath() }
        binding.addAllowedFolderButton.setOnClickListener { addAllowedFolder() }

        binding.pickAppsButton.setOnClickListener {
            AppPicker.show(this, config.hiddenPackages) { picked ->
                update { it.copy(hiddenPackages = picked) }
                renderAll()
            }
        }

        binding.resetButton.setOnClickListener {
            config = HiderConfig()
            Prefs.save(this, config)
            renderAll()
        }
        binding.aboutButton.setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }

        binding.addOverrideButton.setOnClickListener { addOverride() }

        binding.checkNativeStatusButton.setOnClickListener { refreshNativeCompanionStatus() }
        binding.installNativeCompanionButton.setOnClickListener { installNativeCompanion() }
        binding.uninstallNativeCompanionButton.setOnClickListener { uninstallNativeCompanion() }
    }

    private fun registerLiveStatus() {
        StatusReporter.register(this) { status ->
            runOnUiThread {
                binding.statusText.text = when {
                    !status.serviceConnected -> getString(R.string.status_setup_hint)
                    status.scope.isEmpty() -> getString(
                        R.string.status_active_no_scope,
                        status.frameworkName ?: "?",
                        status.frameworkVersion ?: "?",
                    )
                    else -> getString(
                        R.string.status_active_fmt,
                        status.frameworkName ?: "?",
                        status.frameworkVersion ?: "?",
                        status.scope.joinToString(", "),
                    )
                }
            }
        }
    }

    // --- Native Zygisk companion -------------------------------------------------------------

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun offRootThread(block: () -> Unit) {
        Thread(block, "stealthroot-su").start()
    }

    private fun refreshNativeCompanionStatus() {
        binding.nativeCompanionStatus.setText(R.string.native_companion_status_unknown)
        offRootThread {
            val status = NativeCompanionInstaller.checkStatus()
            mainHandler.post {
                binding.nativeCompanionStatus.text = if (status.installed) {
                    getString(R.string.native_companion_status_installed, status.versionName ?: "v1")
                } else {
                    getString(R.string.native_companion_status_not_installed)
                }
            }
        }
    }

    private fun installNativeCompanion() {
        Toast.makeText(this, R.string.native_companion_needs_root, Toast.LENGTH_LONG).show()
        offRootThread {
            val ok = NativeCompanionInstaller.install(applicationContext)
            mainHandler.post {
                Toast.makeText(
                    this,
                    if (ok) R.string.native_companion_installed_reboot else R.string.native_companion_failed,
                    Toast.LENGTH_LONG,
                ).show()
                refreshNativeCompanionStatus()
            }
        }
    }

    private fun uninstallNativeCompanion() {
        offRootThread {
            val ok = NativeCompanionInstaller.uninstall()
            mainHandler.post {
                if (ok) Toast.makeText(this, R.string.native_companion_uninstalled, Toast.LENGTH_SHORT).show()
                refreshNativeCompanionStatus()
            }
        }
    }

    // --- Per-app overrides ---------------------------------------------------------------------

    private fun addOverride() {
        AppPicker.show(this, emptySet()) { picked ->
            if (picked.isEmpty()) return@show
            val title = if (picked.size == 1) {
                getString(R.string.override_dialog_title_fmt, picked.first())
            } else {
                getString(R.string.override_dialog_title_fmt, "${picked.size} apps")
            }
            // Multiple apps picked at once: start every field at "Default" rather than guessing
            // from one of them, since their existing overrides (if any) may already differ.
            val seed = if (picked.size == 1) config.perAppOverrides[picked.first()] ?: AppOverride() else AppOverride()
            PerAppOverrideDialog.show(this, seed, title) { override ->
                update {
                    var next = it
                    for (pkg in picked) {
                        next = if (override.isNoOp()) {
                            next.copy(perAppOverrides = next.perAppOverrides - pkg)
                        } else {
                            next.copy(perAppOverrides = next.perAppOverrides + (pkg to override))
                        }
                    }
                    next
                }
                renderAll()
            }
        }
    }

    private inline fun update(transform: (HiderConfig) -> HiderConfig) {
        config = transform(config)
        Prefs.save(this, config)
    }

    private fun renderAll() {
        binding.masterSwitch.isChecked = config.masterEnabled
        binding.switchSuBinaries.isChecked = config.hideSuBinaries
        binding.switchRootApps.isChecked = config.hideRootApps
        binding.switchBuildTags.isChecked = config.patchBuildTags
        binding.switchMounts.isChecked = config.filterMounts
        binding.switchMapsEntries.isChecked = config.hideMapsEntries
        binding.switchNativeMount.isChecked = config.nativeMountHiding

        binding.switchRecovery.isChecked = config.hideRecoveryPaths
        binding.switchSdcardNonStd.isChecked = config.hideNonStandardSdcard
        binding.switchAndroidNonStd.isChecked = config.hideNonStandardAndroidSubfolders
        binding.switchLocalTmp.isChecked = config.hideLocalTmp
        binding.switchPty.isChecked = config.hidePty

        renderList(binding.packageListContainer, config.hiddenPackages) { pkg ->
            update { it.copy(hiddenPackages = it.hiddenPackages - pkg) }
        }
        renderList(binding.pathListContainer, config.hiddenPaths) { path ->
            update { it.copy(hiddenPaths = it.hiddenPaths - path) }
        }
        renderList(binding.allowedFolderListContainer, config.allowedSdcardFolders) { folder ->
            update { it.copy(allowedSdcardFolders = it.allowedSdcardFolders - folder) }
        }
        renderOverrideList()
    }

    private fun renderOverrideList() {
        val container = binding.overrideListContainer
        container.removeAllViews()
        val entries = config.perAppOverrides.entries.sortedBy { it.key }
        if (entries.isEmpty()) {
            val empty = TextView(this).apply {
                setText(R.string.overrides_empty)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.stealth_accent))
                textSize = 12f
            }
            container.addView(empty)
            return
        }
        val inflater = LayoutInflater.from(this)
        for ((pkg, override) in entries) {
            val row = ItemHiddenEntryBinding.inflate(inflater, container, false)
            row.entryText.text = "$pkg: ${PerAppOverrideDialog.summarize(override)}"
            row.removeButton.setOnClickListener {
                update { it.copy(perAppOverrides = it.perAppOverrides - pkg) }
                renderAll()
            }
            container.addView(row.root)
        }
    }

    private inline fun renderList(
        container: LinearLayout,
        entries: Set<String>,
        crossinline onRemove: (String) -> Unit,
    ) {
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        entries.sorted().forEach { entry ->
            val row = ItemHiddenEntryBinding.inflate(inflater, container, false)
            row.entryText.text = entry
            row.removeButton.setOnClickListener {
                onRemove(entry)
                renderAll()
            }
            container.addView(row.root)
        }
    }

    private fun addPackage() {
        val value = binding.packageInput.text?.toString()?.trim().orEmpty()
        if (value.isEmpty() || !value.contains('.') || value.contains(' ')) {
            Toast.makeText(this, R.string.toast_invalid_package, Toast.LENGTH_SHORT).show()
            return
        }
        if (value in config.hiddenPackages) {
            Toast.makeText(this, R.string.toast_already_present, Toast.LENGTH_SHORT).show()
            return
        }
        update { it.copy(hiddenPackages = it.hiddenPackages + value) }
        binding.packageInput.setText("")
        renderAll()
    }

    private fun addPath() {
        val value = binding.pathInput.text?.toString()?.trim().orEmpty()
        if (!value.startsWith("/")) {
            Toast.makeText(this, R.string.toast_invalid_path, Toast.LENGTH_SHORT).show()
            return
        }
        if (value in config.hiddenPaths) {
            Toast.makeText(this, R.string.toast_already_present, Toast.LENGTH_SHORT).show()
            return
        }
        update { it.copy(hiddenPaths = it.hiddenPaths + value) }
        binding.pathInput.setText("")
        renderAll()
    }

    private fun addAllowedFolder() {
        val value = binding.allowedFolderInput.text?.toString()?.trim().orEmpty()
        if (value.isEmpty() || value.contains('/')) {
            Toast.makeText(this, R.string.toast_invalid_folder, Toast.LENGTH_SHORT).show()
            return
        }
        if (config.allowedSdcardFolders.any { it.equals(value, ignoreCase = true) }) {
            Toast.makeText(this, R.string.toast_already_present, Toast.LENGTH_SHORT).show()
            return
        }
        update { it.copy(allowedSdcardFolders = it.allowedSdcardFolders + value) }
        binding.allowedFolderInput.setText("")
        renderAll()
    }
}
