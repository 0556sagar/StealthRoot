package com.sagar.stealthroot.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.sagar.stealthroot.R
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

        binding.masterSwitch.setOnCheckedChangeListener { _, checked -> update { it.copy(masterEnabled = checked) } }
        binding.switchSuBinaries.setOnCheckedChangeListener { _, checked -> update { it.copy(hideSuBinaries = checked) } }
        binding.switchRootApps.setOnCheckedChangeListener { _, checked -> update { it.copy(hideRootApps = checked) } }
        binding.switchBuildTags.setOnCheckedChangeListener { _, checked -> update { it.copy(patchBuildTags = checked) } }
        binding.switchMounts.setOnCheckedChangeListener { _, checked -> update { it.copy(filterMounts = checked) } }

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
