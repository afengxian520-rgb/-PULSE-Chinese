#!/usr/bin/env python3
from pathlib import Path
import argparse
p=argparse.ArgumentParser()
p.add_argument("project_dir",type=Path)
path=p.parse_args().project_dir/"app/src/main/java/com/hyperboost/engine/core/PerformanceEngine.kt"
s=path.read_text(encoding="utf-8")
old="""    /** Ahead-of-time compile a game with its profile to remove JIT micro-stutter. */
    suspend fun compileAppSpeedProfile(packageName: String): Result<String> = runCatching {
        requirePackage(packageName)
    }.fold(
        onSuccess = {
            exec(
                "cmd package compile -m speed-profile -f $packageName",
                "AOT speed compilation completed for $packageName.",
                "Failed compilation",
                ShizukuShellExecutor.LONG_TIMEOUT_MS
            )
        },
        onFailure = { Result.failure<String>(it) }
    )
"""
new="""    /**
     * Package-scoped ART speed-profile compilation.
     * A successful shell exit is not enough: ART may fall back to the verify filter when no
     * usable profile exists. Only report success when verbose output confirms speed-profile.
     */
    suspend fun compileAppSpeedProfile(packageName: String): Result<String> = withContext(Dispatchers.IO) {
        val validation = runCatching { requirePackage(packageName) }
        if (validation.isFailure) {
            return@withContext Result.failure(validation.exceptionOrNull() ?: IllegalArgumentException("Invalid package name"))
        }
        val command = "cmd package compile -m speed-profile -f -v $packageName"
        val shellResult = shell.execute(command, ShizukuShellExecutor.LONG_TIMEOUT_MS).getOrElse {
            return@withContext Result.failure(it)
        }
        if (shellResult.exitCode != 0) {
            return@withContext Result.failure(RuntimeException(
                "ART 应用代码预编译失败：" + shellResult.stderr.ifBlank { shellResult.stdout }
            ))
        }
        val output = shellResult.stdout + "\\n" + shellResult.stderr
        when {
            Regex("actualCompilerFilter\\\\s*=\\\\s*speed-profile", RegexOption.IGNORE_CASE).containsMatchIn(output) ->
                Result.success(packageName + "：已确认使用 ART speed-profile 预编译。")
            Regex("actualCompilerFilter\\\\s*=\\\\s*verify", RegexOption.IGNORE_CASE).containsMatchIn(output) ->
                Result.failure(UnsupportedOperationException(
                    packageName + "：系统没有可用的应用使用画像，ART 仅执行校验，未确认预编译。"
                ))
            else ->
                Result.failure(UnsupportedOperationException(
                    packageName + "：系统未返回可核验的 ART 编译过滤器状态，不能确认预编译已生效。"
                ))
        }
    }
"""
if old in s:
    s=s.replace(old,new,1)
elif new not in s:
    raise SystemExit("compileAppSpeedProfile implementation did not match expected source")
path.write_text(s,encoding="utf-8")
print("ART speed-profile compilation now requires verbose compiler-filter verification.")
