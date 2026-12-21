package com.kiyori.feature.settings.sections

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/** A password transformation masks even short keys and retains offsets for selection. */
internal fun apiKeyVisualTransformation(revealed: Boolean): VisualTransformation =
    if (revealed) VisualTransformation.None else PasswordVisualTransformation()
