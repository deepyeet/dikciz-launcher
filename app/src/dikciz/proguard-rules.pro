# LuaJ resolves library function classes by name and invokes their no-argument constructors.
-keep class org.luaj.vm2.lib.** { *; }

# Preserve Rhino built-in member names used by reflective registration.
-keep,allowshrinking class org.mozilla.javascript.** { *; }
-keep class org.mozilla.javascript.Interpreter { *; }

# Interpreter mode and JSON-only bindings exclude desktop compiler, JavaBeans and JSR-223 paths.
-dontwarn jdk.dynalink.**
-dontwarn java.beans.**
-dontwarn javax.script.**

# Shizuku (0.93.0): the provider is named in the manifest and
# the API transacts by descriptor; renaming breaks the bridge.
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
