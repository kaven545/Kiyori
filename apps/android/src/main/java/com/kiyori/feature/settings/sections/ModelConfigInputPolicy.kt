package com.kiyori.feature.settings.sections

import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.SummaryTriggerMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Pure input/validation rules shared by the model configuration editors.
 *
 * Keeping locale-sensitive decimal handling, numeric range checks and JSON object checks here
 * makes them unit-testable without Compose/Android and prevents the debounced auto-save paths
 * from accepting values that the editor UI considers invalid.
 */
internal object ModelConfigInputPolicy {
    /** Formats a decimal for an input field without locale-specific decimal separators. */
    fun formatDecimal(value: Float?): String {
        if (value == null || !value.isFinite()) return ""
        if (value % 1f == 0f) return value.toLong().toString()
        return value.toString()
    }

    /**
     * Parses user decimal input. Both '.' and ',' are accepted because some IMEs emit a comma
     * even though persisted/parsed values use the locale-independent dot form.
     */
    fun parseDecimal(text: String): Float? {
        val normalized = text.trim().replace(',', '.')
        if (normalized.isEmpty()) return null
        return normalized.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    /** OBJECT parameters are consumed as JSON objects or arrays by providers. */
    fun isValidObjectParameterJson(text: String): Boolean {
        val element =
            try {
                Json.parseToJsonElement(text)
            } catch (e: Exception) {
                return false
            }
        return element is JsonObject || element is JsonArray
    }

    sealed interface NumericInputResult<out T> {
        data class Valid<T>(val value: T) : NumericInputResult<T>

        data object InvalidFormat : NumericInputResult<Nothing>

        data object OutOfRange : NumericInputResult<Nothing>
    }

    fun validateInt(text: String, min: Int?, max: Int?): NumericInputResult<Int> {
        val value = text.trim().toIntOrNull() ?: return NumericInputResult.InvalidFormat
        if (min != null && value < min) return NumericInputResult.OutOfRange
        if (max != null && value > max) return NumericInputResult.OutOfRange
        return NumericInputResult.Valid(value)
    }

    fun validateFloat(text: String, min: Float?, max: Float?): NumericInputResult<Float> {
        val value = parseDecimal(text) ?: return NumericInputResult.InvalidFormat
        if (min != null && value < min) return NumericInputResult.OutOfRange
        if (max != null && value > max) return NumericInputResult.OutOfRange
        return NumericInputResult.Valid(value)
    }

    fun isValidValueForType(type: ParameterValueType, text: String): Boolean =
        when (type) {
            ParameterValueType.INT -> text.trim().toIntOrNull() != null
            ParameterValueType.FLOAT -> parseDecimal(text) != null
            ParameterValueType.STRING -> true
            ParameterValueType.BOOLEAN ->
                text.trim().equals("true", ignoreCase = true) ||
                    text.trim().equals("false", ignoreCase = true)
            ParameterValueType.OBJECT -> isValidObjectParameterJson(text)
        }

    /**
     * Keeps an edited parameter's current value only when it still matches the selected type
     * and range. Changing STRING -> INT/FLOAT would otherwise carry a non-numeric currentValue
     * into persistence and crash the typed converter.
     */
    fun currentValueForTypeSwitch(
        originalTypeName: String?,
        originalValue: String?,
        newType: ParameterValueType,
        newDefaultValue: String,
        newMinValue: String? = null,
        newMaxValue: String? = null,
    ): String {
        if (originalTypeName != newType.name || originalValue == null) return newDefaultValue
        if (!isValidValueForType(newType, originalValue)) return newDefaultValue
        if (newType == ParameterValueType.INT) {
            val value = originalValue.trim().toIntOrNull() ?: return newDefaultValue
            val min = newMinValue?.trim()?.toIntOrNull()
            val max = newMaxValue?.trim()?.toIntOrNull()
            if ((min != null && value < min) || (max != null && value > max)) {
                return newDefaultValue
            }
        } else if (newType == ParameterValueType.FLOAT) {
            val value = parseDecimal(originalValue) ?: return newDefaultValue
            val min = newMinValue?.let(::parseDecimal)
            val max = newMaxValue?.let(::parseDecimal)
            if ((min != null && value < min) || (max != null && value > max)) {
                return newDefaultValue
            }
        }
        return originalValue
    }

    enum class ContextSettingsInputError {
        INVALID_CONTEXT_LENGTH,
        INVALID_MAX_CONTEXT_LENGTH,
    }

    sealed interface ContextSettingsResolution {
        data object NoOp : ContextSettingsResolution

        data class Invalid(val error: ContextSettingsInputError) : ContextSettingsResolution

        data class Persist(val contextLength: Float, val maxContextLength: Float) :
            ContextSettingsResolution
    }

    fun resolveContextSettings(
        contextText: String,
        maxText: String,
        current: ModelConfigData,
    ): ContextSettingsResolution {
        val contextValue = parseDecimal(contextText)
        val maxValue = parseDecimal(maxText)
        if (contextValue == null || contextValue <= 0f) {
            return ContextSettingsResolution.Invalid(
                ContextSettingsInputError.INVALID_CONTEXT_LENGTH
            )
        }
        if (maxValue == null || maxValue < contextValue) {
            return ContextSettingsResolution.Invalid(
                ContextSettingsInputError.INVALID_MAX_CONTEXT_LENGTH
            )
        }
        if (current.contextLength == contextValue && current.maxContextLength == maxValue) {
            return ContextSettingsResolution.NoOp
        }
        return ContextSettingsResolution.Persist(contextValue, maxValue)
    }

    enum class SummarySettingsInputError {
        INVALID_RATIO_THRESHOLD,
        INVALID_ABSOLUTE_THRESHOLD,
        INVALID_MESSAGE_COUNT,
    }

    sealed interface SummarySettingsResolution {
        data object NoOp : SummarySettingsResolution

        data class Invalid(val error: SummarySettingsInputError) : SummarySettingsResolution

        data class Persist(
            val enableSummary: Boolean,
            val summaryTokenThreshold: Float,
            val summaryTriggerMode: SummaryTriggerMode,
            val summaryTokenLimit: Float,
            val enableSummaryByMessageCount: Boolean,
            val summaryMessageCountThreshold: Int,
        ) : SummarySettingsResolution
    }

    fun resolveSummarySettings(
        enableSummary: Boolean,
        summaryTokenThresholdText: String,
        enableSummaryByMessageCount: Boolean,
        summaryMessageCountThresholdText: String,
        useAbsoluteSummaryThreshold: Boolean,
        summaryTokenLimitText: String,
        current: ModelConfigData,
    ): SummarySettingsResolution {
        if (!enableSummary) {
            if (!current.enableSummary) return SummarySettingsResolution.NoOp
            return SummarySettingsResolution.Persist(
                enableSummary = false,
                summaryTokenThreshold = current.summaryTokenThreshold,
                summaryTriggerMode = current.summaryTriggerMode,
                summaryTokenLimit = current.summaryTokenLimit,
                enableSummaryByMessageCount = current.enableSummaryByMessageCount,
                summaryMessageCountThreshold = current.summaryMessageCountThreshold,
            )
        }

        val ratioThreshold =
            if (useAbsoluteSummaryThreshold) {
                current.summaryTokenThreshold
            } else {
                parseDecimal(summaryTokenThresholdText)
                    ?: return SummarySettingsResolution.Invalid(
                        SummarySettingsInputError.INVALID_RATIO_THRESHOLD
                    )
            }
        val tokenLimit =
            if (useAbsoluteSummaryThreshold) {
                val parsed = parseDecimal(summaryTokenLimitText)
                val contextBudget = minOf(current.contextLength, current.maxContextLength)
                if (parsed == null || parsed <= 0f || parsed >= contextBudget) {
                    return SummarySettingsResolution.Invalid(
                        SummarySettingsInputError.INVALID_ABSOLUTE_THRESHOLD
                    )
                }
                parsed
            } else {
                current.summaryTokenLimit
            }
        if (!useAbsoluteSummaryThreshold && (ratioThreshold <= 0f || ratioThreshold >= 1f)) {
            return SummarySettingsResolution.Invalid(
                SummarySettingsInputError.INVALID_RATIO_THRESHOLD
            )
        }
        val triggerMode =
            if (useAbsoluteSummaryThreshold) {
                SummaryTriggerMode.TOKENS
            } else {
                SummaryTriggerMode.RATIO
            }
        val parsedMessageCount = summaryMessageCountThresholdText.trim().toIntOrNull()
        if (enableSummaryByMessageCount && (parsedMessageCount == null || parsedMessageCount <= 0)) {
            return SummarySettingsResolution.Invalid(
                SummarySettingsInputError.INVALID_MESSAGE_COUNT
            )
        }
        val nextMessageCount =
            if (enableSummaryByMessageCount) {
                parsedMessageCount ?: current.summaryMessageCountThreshold
            } else {
                current.summaryMessageCountThreshold
            }
        val isNoOp =
            current.enableSummary == enableSummary &&
                current.summaryTokenThreshold == ratioThreshold &&
                current.summaryTriggerMode == triggerMode &&
                current.summaryTokenLimit == tokenLimit &&
                current.enableSummaryByMessageCount == enableSummaryByMessageCount &&
                current.summaryMessageCountThreshold == nextMessageCount
        if (isNoOp) return SummarySettingsResolution.NoOp
        return SummarySettingsResolution.Persist(
            enableSummary = enableSummary,
            summaryTokenThreshold = ratioThreshold,
            summaryTriggerMode = triggerMode,
            summaryTokenLimit = tokenLimit,
            enableSummaryByMessageCount = enableSummaryByMessageCount,
            summaryMessageCountThreshold = nextMessageCount,
        )
    }
}
