# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# 保留 Shizuku 相关类
-keep class rikka.shizuku.** { *; }

# 保留 Shower 相关 Binder IPC 类型，确保与 shower-server.jar 的类名保持一致
-keep class com.ai.assistance.shower.ShowerBinderContainer { *; }
-keep class com.ai.assistance.shower.IShowerService { *; }
-keep class com.ai.assistance.shower.IShowerVideoSink { *; }

# 保留自定义的 UserService 类及 AIDL 接口
-keep class com.ai.assistance.operit.core.tools.system.shizuku.OperitShizukuShellUserService { *; }
-keep class com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellService { *; }
-keep interface com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellService { *; }
-keep class com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellCallback { *; }
-keep interface com.ai.assistance.operit.core.tools.system.shizuku.IOperitShizukuShellCallback { *; }
-keep class com.lyneon.cytoidinfoquerier.service.FileService { *; }
-keep class com.lyneon.cytoidinfoquerier.IFileService { *; }
-keep interface com.lyneon.cytoidinfoquerier.IFileService { *; }

# 保留 ServiceConnection 和 Binder 相关方法
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# 保留 QuickJS 反射绑定对象
-keep class com.ai.assistance.operit.core.tools.javascript.JsEngine$JsToolCallInterface { *; }

# Rules to suppress R8 warnings about missing classes
# SVG Support
-dontwarn com.caverock.androidsvg.SVG
-dontwarn com.caverock.androidsvg.SVGParseException

# Java AWT classes (not available on Android)
-dontwarn java.awt.**
-dontwarn java.awt.color.**
-dontwarn java.awt.geom.**
-dontwarn java.awt.image.**

# Image processing libraries
-dontwarn javax.imageio.**
-dontwarn javax.xml.stream.**

# Saxon XML
-dontwarn net.sf.saxon.**

# Apache Batik
-dontwarn org.apache.batik.**

# OSGi Framework
-dontwarn org.osgi.framework.**

# XZ compression
-dontwarn org.tukaani.xz.**

# POI dependencies
-dontwarn org.apache.poi.xslf.draw.**
-dontwarn org.apache.poi.xslf.usermodel.**
-dontwarn org.apache.poi.util.**

# PDF Box dependencies
-dontwarn org.apache.pdfbox.**
-dontwarn org.apache.fontbox.**

# Apache commons compress
-dontwarn org.apache.commons.compress.archivers.sevenz.**

# xmlbeans
-dontwarn org.apache.xmlbeans.**

# GIF handling
-dontwarn pl.droidsonroids.gif.**

# Reactor BlockHound integration with Netty
-dontwarn reactor.blockhound.integration.BlockHoundIntegration
-dontwarn io.netty.util.internal.Hidden$NettyBlockHoundIntegration

# Plugins look up host types and members by name. Allow R8 to optimize ordinary code.
-dontobfuscate
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,MethodParameters,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }

# Kotlin reflection creates screens and reads route properties.
-keep class com.ai.assistance.operit.ui.main.screens.Screen { *; }
-keep class com.ai.assistance.operit.ui.main.screens.Screen$* { *; }
-keep class com.ai.assistance.operit.ui.features.packages.market.MarketInstallMarker { *; }

# Gson records, MCP configuration, memory entities and generated database adapters.
-keep class com.ai.assistance.operit.data.model.** { *; }
-keep class com.ai.assistance.operit.data.repository.*Avatar* { *; }
-keep class com.ai.assistance.operit.data.preferences.CharacterCardManager$* { *; }
-keep class com.ai.assistance.operit.data.mcp.MCPLocalServer$MCPConfig* { *; }
-keep class com.ai.assistance.operit.data.db.** { *; }
-keep @io.objectbox.annotation.Entity class * { *; }

# Java bridge entry points referenced from ToolPkg scripts rather than Kotlin.
-keep class com.ai.assistance.operit.data.api.CodexAuthManager* { *; }
-keep class com.ai.assistance.operit.data.api.CodexUsageSnapshot* { *; }
-keep class com.ai.assistance.operit.data.preferences.ApiPreferences* { *; }
-keep class com.ai.assistance.operit.api.chat.EnhancedAIService { public *; }
-keep class com.ai.assistance.operit.api.chat.EnhancedAIService$* { public *; }
-keep class com.ai.assistance.operit.core.application.ActivityLifecycleManager* { public *; }
-keep class com.ai.assistance.operit.core.chat.hooks.** { public *; }
-keep class com.ai.assistance.operit.core.chat.plugins.** { public *; }
-keep class com.ai.assistance.operit.core.config.SystemPromptConfig* { public *; }
-keep class com.ai.assistance.operit.core.subpack.KeyStoreHelper* { public *; }
-keep class com.ai.assistance.operit.plugins.** { public *; }
-keep class com.ai.assistance.operit.util.OCRUtils* { public *; }
-keep class com.ai.assistance.operit.util.WaifuMessageProcessor* { public *; }
-keep class com.ai.assistance.operit.integrations.tasker.** { *; }
-keep class com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime* { *; }
-keepclassmembers class * implements com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime$HostBridge {
    public java.lang.String onCall(java.lang.String,java.lang.String);
}

# JNI callbacks, native signatures and fields read by the formula renderer.
-keepclasseswithmembers,includedescriptorclasses class com.ai.assistance.** {
    native <methods>;
}
-keep class com.ai.assistance.operit.terminal.Pty* { *; }
-keep class com.ai.assistance.fbx.** { *; }
-keep class com.ai.assistance.mmd.** { *; }
-keepclassmembers class org.scilab.forge.jlatexmath.TeXParser { int pos; }
-keepclassmembers class ru.noties.jlatexmath.JLatexMathDrawable$* { <fields>; }
-keep class com.k2fsa.** { *; }
-keep class com.dragonbones.** { *; }
-keep class ai.onnxruntime.** { *; }
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class io.objectbox.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.android.filament.** { *; }
-keep class androidx.compose.material.icons.filled.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class * extends com.google.gson.reflect.TypeToken { *; }
-keep class org.openxmlformats.schemas.** { *; }
-keep class org.apache.xmlbeans.impl.schema.** { *; }
-keep class **.TypeSystemHolder { *; }
-keep class com.ai.assistance.operit.data.api.CodexUsageWindow* { *; }
-keep class kotlin.Result { *; }
-keep class com.ai.assistance.operit.data.preferences.PersonaCardChatHistoryManager$ChatMessage { *; }
-keep class com.ai.assistance.operit.ui.common.displays.JLatexMathCompatMacros { *; }
-keep class org.scilab.forge.jlatexmath.PredefinedCommands { *; }
-keep class org.scilab.forge.jlatexmath.PredefMacros { *; }

# BC resolves its service mappings and implementation classes by name for PKCS12/BKS.
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
