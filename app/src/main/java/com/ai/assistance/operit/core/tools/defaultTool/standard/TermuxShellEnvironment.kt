package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.content.Context
import android.content.pm.PackageManager
import com.ai.assistance.operit.core.tools.system.AndroidPermissionLevel
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences
import com.ai.assistance.operit.util.AndroidUserPathUtils
import java.util.Base64

/** Only the system su and system utilities run before verifying the target identity. */
internal object TermuxShellEnvironment {
    private const val PACKAGE = "com.termux"
    private const val INET = 3003
    private val programName = Regex("[A-Za-z0-9_][A-Za-z0-9_.+-]*")

    fun prepare(context: Context, command: String, workdir: String, requires: String): String {
        check(androidPermissionPreferences.getPreferredPermissionLevel() == AndroidPermissionLevel.ROOT) {
            "Termux requires Operit Root mode"
        }
        val info = try {
            context.packageManager.getPackageInfo(PACKAGE, PackageManager.GET_GIDS)
        } catch (_: PackageManager.NameNotFoundException) {
            error("Termux is not installed for this Android user")
        }
        val uid = checkNotNull(info.applicationInfo).uid
        check(info.gids?.contains(INET) == true) { "Termux has no Android network group" }
        val files = if (AndroidUserPathUtils.currentUserId() == 0) "/data/data/com.termux/files"
            else AndroidUserPathUtils.currentUserPackageFilesPath(PACKAGE)
        return build(uid, files, command, workdir, requires)
    }

    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    internal fun build(uid: Int, files: String, command: String, workdir: String, requires: String): String {
        require(uid >= 10000 && command.isNotBlank() && '\u0000' !in command && '\u0000' !in workdir)
        val programs = requires.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.distinct()
        require(programs.all { programName.matches(it) }) { "requires must list simple program names" }
        val home = "$files/home"
        val prefix = "$files/usr"
        val directory = when {
            workdir.isBlank() || workdir == "~" -> home
            workdir.startsWith("/") -> workdir
            else -> "$home/" + workdir.removePrefix("~/")
        }
        val script = buildString {
            appendLine("cd -- " + quote(directory) + " || exit 72")
            for (program in programs) {
                appendLine("command -v -- $program >/dev/null || { echo 'Missing Termux command: $program' >&2; exit 127; }")
            }
            append(command)
        }
        // Keep arbitrary multiline scripts out of RootShellExecutor's run-as parser.
        val payload = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_8))
        val child = listOf(
            """[ "$(/system/bin/id -u)" = "$uid" ] && [ "$(/system/bin/id -g)" = "$uid" ] || { echo 'Termux identity mismatch' >&2; exit 77; }""",
            """case " $(/system/bin/id -G) " in *" $INET "*) ;; *) echo 'Termux network group missing' >&2; exit 77;; esac""",
            "[ -x $prefix/bin/bash ] || { echo 'Termux Bash is unavailable' >&2; exit 127; }",
            "[ -d $home ] && [ -x $home ] || { echo 'Termux HOME unavailable' >&2; exit 72; }",
            "[ -d $prefix/tmp ] && [ -w $prefix/tmp ] && [ -x $prefix/tmp ] || { echo 'Termux TMPDIR is not writable' >&2; exit 73; }",
            """script=$(printf %s $payload | /system/bin/base64 -d) || exit 65""",
            "exec /system/bin/env -i HOME=$home PREFIX=$prefix TMPDIR=$prefix/tmp " +
                "PATH=$prefix/bin:/system/bin LD_LIBRARY_PATH=$prefix/lib SHELL=$prefix/bin/bash " +
                "LANG=C.UTF-8 ANDROID_ROOT=/system ANDROID_DATA=/data GIT_TERMINAL_PROMPT=0 " +
                "$prefix/bin/bash --noprofile --norc -c \"\$script\" </dev/null 2>&1"
        ).joinToString("; ")
        val wrapper = "/system/bin/su -M -g $uid -G $INET -G $uid $uid -c " + quote(child)
        require(wrapper.length < 131072) { "Termux script too long. Write a file and invoke it with bash." }
        return wrapper
    }
}
