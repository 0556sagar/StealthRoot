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

        config = Prefs.loadLocal(this)
        renderAll()

        binding.masterSwitch.setOnCheckedChangeListener { _, checked -> update { it.copy(masterEnabled = checked) } }
        binding.switchSuBinaries.setOnCheckedChangeListener { _, checked -> update { it.copy(hideSuBinaries = checked) } }
        binding.switchRootApps.setOnCheckedChangeListener { _, checked -> update { it.copy(hideRootApps = checked) } }
        binding.switchBuildTags.setOnCheckedChangeListener { _, checked -> update { it.copy(patchBuildTags = checked) } }
        binding.switchMounts.setOnCheckedChangeListener { _, checked -> update { it.copy(filterMounts = checked) } }

        binding.addPackageButton.setOnClickListener { addPackage() }
        binding.addPathButton.setOnClickListener { addPath() }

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

        renderList(binding.packageListContainer, config.hiddenPackages) { pkg ->
            update { it.copy(hiddenPackages = it.hiddenPackages - pkg) }
        }
        renderList(binding.pathListContainer, config.hiddenPaths) { path ->
            update { it.copy(hiddenPaths = it.hiddenPaths - path) }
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
}
