# Keep Shizuku provider and API classes (they are referenced from the manifest / by name).
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# App classes: UserService is instantiated by name in the Shizuku-spawned shell process and the
# AIDL interface must keep its transaction descriptors, so keep our whole package intact.
-keep class com.appkiller.** { *; }
