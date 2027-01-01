"""Shared helper to compile mixed Java/Kotlin sources in unit tests using Gradle-cached Kotlin 2.1.x."""
from __future__ import annotations

import functools
import glob
import os
import subprocess
from pathlib import Path
from typing import Iterable, Sequence

KOTLIN_VERSION = '2.1.21'
_GRADLE_CACHE = Path.home() / '.gradle' / 'caches'


def _find_jar(pattern: str, required: bool = True) -> Path | None:
    hits = sorted(glob.glob(str(_GRADLE_CACHE / pattern), recursive=True))
    if hits:
        return Path(hits[0])
    if required:
        raise FileNotFoundError(
            f'未在 Gradle 缓存 {_GRADLE_CACHE} 中找到 {pattern}；请先执行一次 Gradle 编译以下载 Kotlin 编译器依赖。'
        )
    return None


@functools.lru_cache(maxsize=1)
def kotlin_compiler_jars() -> tuple[Path, ...]:
    jars = [
        _find_jar(f'modules-2/files-2.1/org.jetbrains.kotlin/kotlin-compiler-embeddable/{KOTLIN_VERSION}/*/kotlin-compiler-embeddable-{KOTLIN_VERSION}.jar'),
        _find_jar(f'modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/{KOTLIN_VERSION}/*/kotlin-stdlib-{KOTLIN_VERSION}.jar'),
        _find_jar(f'modules-2/files-2.1/org.jetbrains.kotlin/kotlin-script-runtime/{KOTLIN_VERSION}/*/kotlin-script-runtime-{KOTLIN_VERSION}.jar'),
        _find_jar('modules-2/files-2.1/org.jetbrains.kotlin/kotlin-reflect/1.6.10/*/kotlin-reflect-1.6.10.jar'),
        _find_jar(f'modules-2/files-2.1/org.jetbrains.kotlin/kotlin-daemon-embeddable/{KOTLIN_VERSION}/*/kotlin-daemon-embeddable-{KOTLIN_VERSION}.jar'),
        _find_jar('modules-2/files-2.1/org.jetbrains.intellij.deps/trove4j/1.0.20200330/*/trove4j-1.0.20200330.jar'),
        _find_jar('modules-2/files-2.1/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.0/*/kotlinx-coroutines-core-jvm-1.8.0.jar'),
        _find_jar('modules-2/files-2.1/org.jetbrains/annotations/23.0.0/*/annotations-23.0.0.jar', required=False),
    ]
    return tuple(j for j in jars if j is not None)


@functools.lru_cache(maxsize=1)
def kotlin_runtime_cp() -> tuple[Path, ...]:
    stdlib = _find_jar(
        f'modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/{KOTLIN_VERSION}/*/kotlin-stdlib-{KOTLIN_VERSION}.jar'
    )
    return (stdlib,)


def resolve_toast_source(root: Path, stem: str) -> Path:
    shared_base = root / 'shared' / 'src' / 'com' / 'alice' / 'toast'
    base = root / 'src' / 'com' / 'alice' / 'toast'
    for directory in (shared_base, base):
        kt = directory / f'{stem}.kt'
        if kt.is_file():
            return kt
        java = directory / f'{stem}.java'
        if java.is_file():
            return java
    return base / f'{stem}.java'


def compile_mixed_sources(
    sources: Sequence[Path | str],
    out_dir: Path | str,
    classpath: Iterable[Path | str] = (),
    release: str = '11',
    check: bool = True,
) -> subprocess.CompletedProcess[str]:
    paths = [str(p) for p in sources]
    kt_files = [p for p in paths if p.endswith('.kt')]
    java_files = [p for p in paths if p.endswith('.java')]
    out = str(out_dir)
    cp_list = [str(p) for p in classpath]

    if kt_files:
        compiler_cp = os.pathsep.join(str(j) for j in kotlin_compiler_jars())
        stdlib_cp = [str(j) for j in kotlin_runtime_cp()]
        kt_cp = os.pathsep.join([*cp_list, *stdlib_cp])
        cmd = [
            'java', '-cp', compiler_cp,
            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-no-stdlib', '-no-reflect',
            '-jvm-target', release,
            '-d', out,
        ]
        if kt_cp:
            cmd += ['-classpath', kt_cp]
        cmd += [*kt_files, *java_files]
        res = subprocess.run(cmd, capture_output=True, text=True)
        if res.returncode != 0:
            if check:
                raise subprocess.CalledProcessError(res.returncode, cmd, output=res.stdout, stderr=res.stderr)
            return res
        cp_for_java = [out, *cp_list, *stdlib_cp]
    else:
        cp_for_java = cp_list

    if not java_files:
        return subprocess.CompletedProcess([], 0, '', '')

    cmd = ['javac', '--release', release, '-encoding', 'UTF-8', '-d', out]
    if cp_for_java:
        cmd += ['-cp', os.pathsep.join(cp_for_java)]
    cmd += java_files
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0 and check:
        raise subprocess.CalledProcessError(res.returncode, cmd, output=res.stdout, stderr=res.stderr)
    return res
