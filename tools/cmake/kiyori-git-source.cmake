include_guard(GLOBAL)

include(FetchContent)

function(kiyori_normalize_source_token out_var token)
    string(TOLOWER "${token}" normalized_token)
    string(REGEX REPLACE "[^a-z0-9_.-]" "_" normalized_token "${normalized_token}")
    set(${out_var} "${normalized_token}" PARENT_SCOPE)
endfunction()

function(kiyori_git_ref_var out_var dependency_name git_ref)
    string(TOUPPER "${dependency_name}" dependency_key)
    string(REPLACE "-" "_" dependency_key "${dependency_key}")

    set(ref_var "OPERIT_${dependency_key}_GIT_REF")
    if(NOT DEFINED ${ref_var})
        set(${ref_var} "${git_ref}" CACHE STRING "Git ref used to fetch ${dependency_name}")
    endif()

    set(${out_var} "${ref_var}" PARENT_SCOPE)
endfunction()

function(kiyori_migrate_git_ref_default dependency_name old_default new_default)
    kiyori_git_ref_var(ref_var "${dependency_name}" "${new_default}")
    if("${${ref_var}}" STREQUAL "${old_default}")
        # CMakeCache 会保留旧默认值；只迁移已退役默认，保留显式选择的其他候选 ref。
        message(STATUS "Migrating ${dependency_name} source default: ${old_default} -> ${new_default}")
        set(${ref_var} "${new_default}" CACHE STRING "Git ref used to fetch ${dependency_name}" FORCE)
        set(${ref_var} "${new_default}" PARENT_SCOPE)
    endif()
endfunction()

function(kiyori_is_commit_sha out_var token)
    string(LENGTH "${token}" token_length)
    if(token_length EQUAL 40 AND "${token}" MATCHES "^[0-9a-fA-F]+$")
        set(${out_var} TRUE PARENT_SCOPE)
    else()
        set(${out_var} FALSE PARENT_SCOPE)
    endif()
endfunction()

function(kiyori_resolve_git_ref out_var repository git_ref)
    kiyori_is_commit_sha(is_commit_sha "${git_ref}")
    if(is_commit_sha)
        string(TOLOWER "${git_ref}" resolved_sha)
        set(${out_var} "${resolved_sha}" PARENT_SCOPE)
        return()
    endif()

    execute_process(
        COMMAND git ls-remote "${repository}" "${git_ref}" "refs/heads/${git_ref}" "refs/tags/${git_ref}"
        OUTPUT_VARIABLE remote_refs
        ERROR_VARIABLE remote_error
        RESULT_VARIABLE remote_result
        OUTPUT_STRIP_TRAILING_WHITESPACE
        ERROR_STRIP_TRAILING_WHITESPACE
    )

    if(NOT remote_result EQUAL 0 OR "${remote_refs}" STREQUAL "")
        message(FATAL_ERROR "Unable to resolve ${repository} ref '${git_ref}': ${remote_error}")
    endif()

    string(REGEX MATCH "^[0-9a-fA-F]+" resolved_sha "${remote_refs}")
    if("${resolved_sha}" STREQUAL "")
        message(FATAL_ERROR "Unable to parse ${repository} ref '${git_ref}' from: ${remote_refs}")
    endif()

    string(TOLOWER "${resolved_sha}" resolved_sha)
    set(${out_var} "${resolved_sha}" PARENT_SCOPE)
endfunction()

function(kiyori_github_archive_url out_var repository resolved_sha)
    set(repository_without_suffix "${repository}")
    string(REGEX REPLACE "\\.git$" "" repository_without_suffix "${repository_without_suffix}")
    string(REGEX REPLACE "^https://github.com/([^/]+)/(.+)$" "https://github.com/\\1/\\2/archive/${resolved_sha}.tar.gz" archive_url "${repository_without_suffix}")

    if("${archive_url}" STREQUAL "${repository_without_suffix}")
        message(FATAL_ERROR "Only GitHub archive sources are supported by kiyori_github_archive_url: ${repository}")
    endif()

    set(${out_var} "${archive_url}" PARENT_SCOPE)
endfunction()

function(kiyori_declare_git_source dependency_name repository git_ref)
    kiyori_git_ref_var(ref_var "${dependency_name}" "${git_ref}")
    kiyori_resolve_git_ref(resolved_sha "${repository}" "${${ref_var}}")
    kiyori_github_archive_url(archive_url "${repository}" "${resolved_sha}")
    kiyori_normalize_source_token(source_token "${dependency_name}-${resolved_sha}")

    if(NOT DEFINED KIYORI_NATIVE_SOURCE_CACHE OR "${KIYORI_NATIVE_SOURCE_CACHE}" STREQUAL "")
        message(FATAL_ERROR "KIYORI_NATIVE_SOURCE_CACHE must be supplied by the host build")
    endif()
    set(deps_root "${KIYORI_NATIVE_SOURCE_CACHE}")
    set(source_dir "${deps_root}/${source_token}-src")
    # 下载源码可按模块复用；编译树必须跟随本次配置/ABI，不能共享 CMakeCache 和对象文件。
    # FetchContent 名称在单次配置中唯一；binary 不重复完整 SHA，给 Windows 对象路径留空间。
    set(binary_dir "${CMAKE_BINARY_DIR}/kiyori_deps/${dependency_name}")

    # 解压时间作为源码 mtime，避免新归档保留旧时间戳而漏掉依赖重编译。
    if(POLICY CMP0135)
        cmake_policy(SET CMP0135 NEW)
    endif()

    FetchContent_Declare(
        ${dependency_name}
        URL "${archive_url}"
        DOWNLOAD_DIR "${deps_root}/${source_token}-download"
        SOURCE_DIR "${source_dir}"
        BINARY_DIR "${binary_dir}"
        # 获取与配置由各模块分别持有；MakeAvailable 不得自动 add_subdirectory。
        SOURCE_SUBDIR "kiyori-download-only"
        ${ARGN}
    )
endfunction()

function(kiyori_populate_git_source out_source_dir out_binary_dir dependency_name)
    string(TOLOWER "${dependency_name}" dependency_var_prefix)

    FetchContent_GetProperties(${dependency_name})
    if(NOT ${dependency_var_prefix}_POPULATED)
        FetchContent_MakeAvailable(${dependency_name})
    endif()

    set(${out_source_dir} "${${dependency_var_prefix}_SOURCE_DIR}" PARENT_SCOPE)
    set(${out_binary_dir} "${${dependency_var_prefix}_BINARY_DIR}" PARENT_SCOPE)
endfunction()

function(kiyori_prepare_git_source out_source_dir out_binary_dir dependency_name repository git_ref)
    kiyori_declare_git_source("${dependency_name}" "${repository}" "${git_ref}" ${ARGN})
    kiyori_populate_git_source(${out_source_dir} ${out_binary_dir} "${dependency_name}")
    set(${out_source_dir} "${${out_source_dir}}" PARENT_SCOPE)
    set(${out_binary_dir} "${${out_binary_dir}}" PARENT_SCOPE)
endfunction()
