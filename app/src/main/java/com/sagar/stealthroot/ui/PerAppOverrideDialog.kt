package com.sagar.stealthroot.ui

import android.app.Activity
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.sagar.stealthroot.R
import com.sagar.stealthroot.config.AppOverride

/**
 * Tri-state (Default / On / Off) editor for one [AppOverride], used by MainActivity's
 * "Per-app overrides" card. "Default" means `null` - inherit the global switch - which is the
 * whole point of per-app overrides being *overrides* rather than a second full config per app.
 */
object PerAppOverrideDialog {

    private data class Field(
        val labelRes: Int,
        val get: (AppOverride) -> Boolean?,
        val set: (AppOverride, Boolean?) -> AppOverride,
    )

    private val FIELDS = listOf(
        Field(R.string.feature_su_binaries, { it.hideSuBinaries }, { o, v -> o.copy(hideSuBinaries = v) }),
        Field(R.string.feature_root_apps, { it.hideRootApps }, { o, v -> o.copy(hideRootApps = v) }),
        Field(R.string.feature_build_tags, { it.patchBuildTags }, { o, v -> o.copy(patchBuildTags = v) }),
        Field(R.string.feature_mounts, { it.filterMounts }, { o, v -> o.copy(filterMounts = v) }),
        Field(R.string.feature_pty, { it.hidePty }, { o, v -> o.copy(hidePty = v) }),
        Field(R.string.feature_maps, { it.hideMapsEntries }, { o, v -> o.copy(hideMapsEntries = v) }),
        Field(R.string.feature_native_mount, { it.nativeMountHiding }, { o, v -> o.copy(nativeMountHiding = v) }),
    )

    /** `title` is shown as-is; pass something like "Override for com.bank.app" or "Override for 3 apps". */
    fun show(activity: Activity, initial: AppOverride, title: String, onDone: (AppOverride) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_override, null)
        val container = view.findViewById<LinearLayout>(R.id.overrideRowsContainer)
        val inflater = LayoutInflater.from(activity)
        val groups = ArrayList<RadioGroup>(FIELDS.size)

        for (field in FIELDS) {
            val row = inflater.inflate(R.layout.item_override_toggle, container, false)
            row.findViewById<TextView>(R.id.toggleLabel).text = activity.getString(field.labelRes)
            val group = row.findViewById<RadioGroup>(R.id.toggleGroup)
            when (field.get(initial)) {
                true -> group.check(R.id.toggleOn)
                false -> group.check(R.id.toggleOff)
                null -> group.check(R.id.toggleDefault)
            }
            groups += group
            container.addView(row)
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(view)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save) { _, _ ->
                var result = AppOverride()
                for ((index, field) in FIELDS.withIndex()) {
                    val value = when (groups[index].checkedRadioButtonId) {
                        R.id.toggleOn -> true
                        R.id.toggleOff -> false
                        else -> null
                    }
                    result = field.set(result, value)
                }
                onDone(result)
            }
            .show()
    }

    /** One short line summarizing a non-empty override, for the "Per-app overrides" list rows. */
    fun summarize(override: AppOverride): String {
        val parts = buildList {
            override.hideSuBinaries?.let { add("su=${if (it) "on" else "off"}") }
            override.hideRootApps?.let { add("apps=${if (it) "on" else "off"}") }
            override.patchBuildTags?.let { add("tags=${if (it) "on" else "off"}") }
            override.filterMounts?.let { add("mounts=${if (it) "on" else "off"}") }
            override.hidePty?.let { add("pty=${if (it) "on" else "off"}") }
            override.hideMapsEntries?.let { add("maps=${if (it) "on" else "off"}") }
            override.nativeMountHiding?.let { add("native=${if (it) "on" else "off"}") }
        }
        return parts.joinToString(", ")
    }
}
