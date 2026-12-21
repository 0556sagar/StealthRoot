# Keep the Xposed entry point(s) findable by both the modern (java_init.list)
# and legacy (assets/xposed_init) loaders, and keep hook classes' method/field
# names intact since they're resolved by reflection at runtime.
-keep class com.sagar.stealthroot.StealthRootModule { *; }
-keep class com.sagar.stealthroot.hooks.** { *; }
-keepclassmembers class com.sagar.stealthroot.config.** { *; }
-dontwarn de.robv.android.xposed.**
-dontwarn io.github.libxposed.**
