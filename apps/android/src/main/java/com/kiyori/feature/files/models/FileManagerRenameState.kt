package com.kiyori.feature.files.models



data class FileManagerRenameRequest(val name: String, val location: FileManagerLocation)

data class FileManagerRenameState(
    val request: FileManagerRenameRequest? = null,
    val newName: String = "",
    val running: Boolean = false,
    val error: String? = null,
    val unknown: Boolean = false,
)
