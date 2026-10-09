from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]


def find_cmake() -> str | None:
    selected = os.environ.get("KIYORI_CMAKE")
    if selected and Path(selected).is_file():
        return selected
    executable = shutil.which("cmake")
    if executable is not None:
        return executable

    executable_name = "cmake.exe" if os.name == "nt" else "cmake"
    sdk_roots = {
        Path(value)
        for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT")
        if (value := os.environ.get(key))
    }
    for sdk_root in sdk_roots:
        candidates = sorted(
            (sdk_root / "cmake").glob(f"*/bin/{executable_name}"),
            reverse=True,
        )
        if candidates:
            return str(candidates[0])

    return None


class CMakeGitSourceTest(unittest.TestCase):
    def test_commit_sha_detection_is_exact(self) -> None:
        cmake = find_cmake()
        if cmake is None:
            self.skipTest("cmake is not available")

        helper = (REPO_ROOT / "tools/cmake" / "kiyori-git-source.cmake").as_posix()
        script = f'''
include("{helper}")

function(assert_commit_sha token expected)
    kiyori_is_commit_sha(actual "${{token}}")
    if(expected AND NOT actual)
        message(FATAL_ERROR "Expected commit SHA: ${{token}}")
    endif()
    if(NOT expected AND actual)
        message(FATAL_ERROR "Unexpected commit SHA: ${{token}}")
    endif()
endfunction()

assert_commit_sha("0123456789abcdef0123456789abcdef01234567" TRUE)
assert_commit_sha("ABCDEF0123456789ABCDEF0123456789ABCDEF01" TRUE)
assert_commit_sha("0123456789abcdef0123456789abcdef0123456" FALSE)
assert_commit_sha("0123456789abcdef0123456789abcdef012345678" FALSE)
assert_commit_sha("0123456789abcdef0123456789abcdef0123456g" FALSE)
'''

        with tempfile.TemporaryDirectory() as directory:
            script_path = Path(directory) / "test_commit_sha.cmake"
            script_path.write_text(script.strip() + "\n", encoding="utf-8")
            result = subprocess.run(
                [cmake, "-P", str(script_path)],
                cwd=REPO_ROOT,
                capture_output=True,
                text=True,
            )

        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_source_cache_and_binary_trees_are_separate(self) -> None:
        cmake = find_cmake()
        if cmake is None:
            self.skipTest("cmake is not available")
        helper = (REPO_ROOT / "tools/cmake/kiyori-git-source.cmake").as_posix()
        # 拦截声明而不下载：同一源码摘要进入同一模块缓存，每次 ABI/config 使用自己的编译树。
        script = f'''
include("{helper}")
function(FetchContent_Declare name)
    cmake_parse_arguments(input "" "SOURCE_DIR;BINARY_DIR;DOWNLOAD_DIR;URL" "" ${{ARGN}})
    if(NOT input_SOURCE_DIR STREQUAL "${{KIYORI_NATIVE_SOURCE_CACHE}}/fixture-0123456789abcdef0123456789abcdef01234567-src")
        message(FATAL_ERROR "Source cache escaped its host owner")
    endif()
    if(NOT input_BINARY_DIR STREQUAL "${{CMAKE_BINARY_DIR}}/kiyori_deps/fixture")
        message(FATAL_ERROR "Binary tree is shared across configurations")
    endif()
endfunction()
set(KIYORI_NATIVE_SOURCE_CACHE "${{CMAKE_CURRENT_BINARY_DIR}}/source-cache")
set(CMAKE_BINARY_DIR "${{CMAKE_CURRENT_BINARY_DIR}}/arm64-debug")
kiyori_declare_git_source(fixture "https://github.com/example/fixture.git" "0123456789abcdef0123456789abcdef01234567")
set(CMAKE_BINARY_DIR "${{CMAKE_CURRENT_BINARY_DIR}}/arm64-release")
kiyori_declare_git_source(fixture "https://github.com/example/fixture.git" "0123456789abcdef0123456789abcdef01234567")
'''
        with tempfile.TemporaryDirectory() as directory:
            script_path = Path(directory) / "test_layout.cmake"
            script_path.write_text(script, encoding="utf-8")
            result = subprocess.run([cmake, "-P", str(script_path)], cwd=directory,
                                    capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
