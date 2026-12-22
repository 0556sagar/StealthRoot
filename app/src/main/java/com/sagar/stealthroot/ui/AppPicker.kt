package com.sagar.stealthroot.ui

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.sagar.stealthroot.R
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Searchable multi-select dialog of installed apps, so building
 * [com.sagar.stealthroot.config.HiderConfig.hiddenPackages] doesn't require typing exact
 * package names. UI pattern ported from RootFileHider's AppPicker
 * (github.com/0556sagar/RootFileHider).
 */
object AppPicker {

    private class Item(val pkg: String, val label: String, val system: Boolean) {
        val labelLc: String = label.lowercase(Locale.ROOT)
    }

    fun show(activity: Activity, current: Set<String>, onDone: (Set<String>) -> Unit) {
        val pm = activity.packageManager
        val selected = current.toHashSet()
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_picker, null)
        val list = view.findViewById<RecyclerView>(R.id.pickerList)
        val progress = view.findViewById<View>(R.id.pickerProgress)
        val empty = view.findViewById<TextView>(R.id.pickerEmpty)
        val search = view.findViewById<TextInputEditText>(R.id.pickerSearch)
        val systemChip = view.findViewById<Chip>(R.id.pickerSystem)

        val adapter = Adapter(pm, selected, empty)
        list.layoutManager = LinearLayoutManager(activity)
        list.adapter = adapter

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                adapter.filter(s?.toString().orEmpty(), systemChip.isChecked)
            }
        })
        systemChip.setOnCheckedChangeListener { _, checked ->
            adapter.filter(search.text?.toString().orEmpty(), checked)
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.picker_title)
            .setView(view)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_done) { _, _ -> onDone(selected.toHashSet()) }
            .create()
        dialog.setOnDismissListener { adapter.shutdown() }
        dialog.show()

        // Load the installed-app list off the main thread.
        val main = Handler(Looper.getMainLooper())
        Thread({
            val items = ArrayList<Item>()
            val seen = HashSet<String>()
            try {
                for (ai in pm.getInstalledApplications(0)) {
                    if (ai.packageName == activity.packageName) continue
                    val sys = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                    items.add(Item(ai.packageName, pm.getApplicationLabel(ai).toString(), sys))
                    seen.add(ai.packageName)
                }
            } catch (_: Throwable) {
                // leave whatever was loaded
            }
            // Previously selected packages that are no longer visible (not installed on this
            // device/profile) stay in the list so clearing them is still possible.
            for (pkg in selected) {
                if (pkg !in seen) items.add(Item(pkg, pkg, false))
            }
            items.sortWith(compareByDescending<Item> { selected.contains(it.pkg) }.thenBy { it.labelLc })
            main.post {
                progress.visibility = View.GONE
                adapter.setItems(items)
                adapter.filter(search.text?.toString().orEmpty(), systemChip.isChecked)
            }
        }, "app-picker-load").start()
    }

    private class Adapter(
        private val pm: PackageManager,
        private val selected: MutableSet<String>,
        private val empty: TextView,
    ) : RecyclerView.Adapter<Adapter.VH>() {

        private val iconLoader: ExecutorService = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
        private val icons = LruCache<String, Drawable>(200)
        private var all: List<Item> = emptyList()
        private var shown: List<Item> = emptyList()

        fun shutdown() {
            iconLoader.shutdownNow()
        }

        fun setItems(items: List<Item>) {
            all = items
        }

        fun filter(query: String, showSystem: Boolean) {
            val q = query.trim().lowercase(Locale.ROOT)
            shown = all.filter { item ->
                when {
                    item.system && !showSystem && item.pkg !in selected -> false
                    q.isEmpty() -> true
                    else -> item.labelLc.contains(q) || item.pkg.lowercase(Locale.ROOT).contains(q)
                }
            }
            notifyDataSetChanged()
            empty.visibility = if (shown.isEmpty() && all.isNotEmpty()) View.VISIBLE else View.GONE
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app_pick, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = shown[position]
            holder.pkg = item.pkg
            holder.name.text = item.label
            holder.pkgText.text = item.pkg
            holder.check.isChecked = selected.contains(item.pkg)
            holder.itemView.setOnClickListener {
                if (!selected.remove(item.pkg)) selected.add(item.pkg)
                holder.check.isChecked = selected.contains(item.pkg)
            }

            val cached = icons.get(item.pkg)
            if (cached != null) {
                holder.icon.setImageDrawable(cached)
                return
            }
            holder.icon.setImageDrawable(null)
            try {
                iconLoader.execute {
                    val drawable: Drawable = try {
                        pm.getApplicationIcon(item.pkg)
                    } catch (_: PackageManager.NameNotFoundException) {
                        pm.defaultActivityIcon
                    }
                    icons.put(item.pkg, drawable)
                    main.post {
                        if (item.pkg == holder.pkg) holder.icon.setImageDrawable(drawable)
                    }
                }
            } catch (_: RuntimeException) {
                // dialog already closed; executor was shut down
            }
        }

        override fun getItemCount(): Int = shown.size

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.appIcon)
            val name: TextView = view.findViewById(R.id.appName)
            val pkgText: TextView = view.findViewById(R.id.appPkg)
            val check: MaterialCheckBox = view.findViewById(R.id.appCheck)
            var pkg: String? = null
        }
    }
}
