package com.kiyori.feature.settings.sections

import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.SummaryTriggerMode
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelConfigInputPolicyTest {
    private val config = ModelConfigData(id = "test", name = "Test")

    @Test
    fun `decimal formatting and parsing do not depend on default locale`() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val formatted = ModelConfigInputPolicy.formatDecimal(0.7f)
            assertEquals("0.7", formatted)
            assertFalse("German locale must not leak a decimal comma", formatted.contains(','))
            assertEquals("0.75", ModelConfigInputPolicy.formatDecimal(0.75f))
            assertEquals("1050", ModelConfigInputPolicy.formatDecimal(1050f))
            assertEquals(0.7f, ModelConfigInputPolicy.parseDecimal("0,7")!!, 0.0001f)
            assertEquals(0.7f, ModelConfigInputPolicy.parseDecimal("0.7")!!, 0.0001f)
            assertNull(ModelConfigInputPolicy.parseDecimal("NaN"))
            assertNull(ModelConfigInputPolicy.parseDecimal("Infinity"))
            assertNull(ModelConfigInputPolicy.parseDecimal(""))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun `numeric validation rejects malformed values non finite values and out of range values`() {
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.Valid(3),
            ModelConfigInputPolicy.validateInt("3", 1, 5),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.OutOfRange,
            ModelConfigInputPolicy.validateInt("6", 1, 5),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.InvalidFormat,
            ModelConfigInputPolicy.validateInt("x", 1, 5),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.Valid(1.5f),
            ModelConfigInputPolicy.validateFloat("1,5", 0f, 2f),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.InvalidFormat,
            ModelConfigInputPolicy.validateFloat("NaN", 0f, 2f),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.InvalidFormat,
            ModelConfigInputPolicy.validateFloat("Infinity", 0f, 2f),
        )
        assertEquals(
            ModelConfigInputPolicy.NumericInputResult.OutOfRange,
            ModelConfigInputPolicy.validateFloat("2.5", 0f, 2f),
        )
    }

    @Test
    fun `object parameter JSON accepts only objects or arrays`() {
        assertTrue(ModelConfigInputPolicy.isValidObjectParameterJson("{}"))
        assertTrue(ModelConfigInputPolicy.isValidObjectParameterJson("[]"))
        assertTrue(ModelConfigInputPolicy.isValidObjectParameterJson("""{"nested":[1,2]}"""))
        assertFalse(ModelConfigInputPolicy.isValidObjectParameterJson("123"))
        assertFalse(ModelConfigInputPolicy.isValidObjectParameterJson("\"text\""))
        assertFalse(ModelConfigInputPolicy.isValidObjectParameterJson("{broken"))
    }

    @Test
    fun `changing a parameter from string to int resets the current value instead of crashing`() {
        assertEquals(
            "0",
            ModelConfigInputPolicy.currentValueForTypeSwitch(
                originalTypeName = "STRING",
                originalValue = "hello",
                newType = ParameterValueType.INT,
                newDefaultValue = "0",
            ),
        )
        assertEquals(
            "0",
            ModelConfigInputPolicy.currentValueForTypeSwitch(
                originalTypeName = "STRING",
                originalValue = "7",
                newType = ParameterValueType.INT,
                newDefaultValue = "0",
            ),
        )
        assertEquals(
            "7",
            ModelConfigInputPolicy.currentValueForTypeSwitch(
                originalTypeName = "INT",
                originalValue = "7",
                newType = ParameterValueType.INT,
                newDefaultValue = "0",
                newMinValue = "1",
                newMaxValue = "10",
            ),
        )
        assertEquals(
            "0",
            ModelConfigInputPolicy.currentValueForTypeSwitch(
                originalTypeName = "INT",
                originalValue = "-5",
                newType = ParameterValueType.INT,
                newDefaultValue = "0",
                newMinValue = "1",
                newMaxValue = "10",
            ),
        )
    }

    @Test
    fun `context settings validation rejects invalid lengths and accepts comma decimals`() {
        assertTrue(
            ModelConfigInputPolicy.resolveContextSettings("300", "1200", config) is
                ModelConfigInputPolicy.ContextSettingsResolution.Persist,
        )
        assertEquals(
            ModelConfigInputPolicy.ContextSettingsResolution.Persist(272.5f, 1050f),
            ModelConfigInputPolicy.resolveContextSettings("272,5", "1050", config),
        )
        assertEquals(
            ModelConfigInputPolicy.ContextSettingsResolution.Invalid(
                ModelConfigInputPolicy.ContextSettingsInputError.INVALID_CONTEXT_LENGTH
            ),
            ModelConfigInputPolicy.resolveContextSettings("0", "1200", config),
        )
        assertEquals(
            ModelConfigInputPolicy.ContextSettingsResolution.Invalid(
                ModelConfigInputPolicy.ContextSettingsInputError.INVALID_CONTEXT_LENGTH
            ),
            ModelConfigInputPolicy.resolveContextSettings("NaN", "1200", config),
        )
        assertEquals(
            ModelConfigInputPolicy.ContextSettingsResolution.Invalid(
                ModelConfigInputPolicy.ContextSettingsInputError.INVALID_MAX_CONTEXT_LENGTH
            ),
            ModelConfigInputPolicy.resolveContextSettings("1200", "300", config),
        )
        assertEquals(
            ModelConfigInputPolicy.ContextSettingsResolution.NoOp,
            ModelConfigInputPolicy.resolveContextSettings("272", "1050", config),
        )
    }

    @Test
    fun `summary settings validation handles ratio absolute and message count modes`() {
        assertEquals(
            ModelConfigInputPolicy.SummarySettingsResolution.NoOp,
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "0.70",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config,
            ),
        )
        val ratio =
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "0,75",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config,
        )
        assertTrue(ratio is ModelConfigInputPolicy.SummarySettingsResolution.Persist)
        val ratioPersist = ratio as ModelConfigInputPolicy.SummarySettingsResolution.Persist
        assertEquals(0.75f, ratioPersist.summaryTokenThreshold)
        assertEquals(SummaryTriggerMode.RATIO, ratioPersist.summaryTriggerMode)

        assertEquals(
            ModelConfigInputPolicy.SummarySettingsResolution.Invalid(
                ModelConfigInputPolicy.SummarySettingsInputError.INVALID_RATIO_THRESHOLD
            ),
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "1.1",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config,
            ),
        )
        assertEquals(
            ModelConfigInputPolicy.SummarySettingsResolution.Invalid(
                ModelConfigInputPolicy.SummarySettingsInputError.INVALID_ABSOLUTE_THRESHOLD
            ),
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "0.70",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = true,
                summaryTokenLimitText = "272",
                current = config,
            ),
        )
        val absolute =
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "not-used",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = true,
                summaryTokenLimitText = "100",
                current = config,
        )
        assertTrue(absolute is ModelConfigInputPolicy.SummarySettingsResolution.Persist)
        val absolutePersist = absolute as ModelConfigInputPolicy.SummarySettingsResolution.Persist
        assertEquals(SummaryTriggerMode.TOKENS, absolutePersist.summaryTriggerMode)
        assertEquals(100f, absolutePersist.summaryTokenLimit)

        assertEquals(
            ModelConfigInputPolicy.SummarySettingsResolution.Invalid(
                ModelConfigInputPolicy.SummarySettingsInputError.INVALID_MESSAGE_COUNT
            ),
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = true,
                summaryTokenThresholdText = "0.70",
                enableSummaryByMessageCount = true,
                summaryMessageCountThresholdText = "0",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config,
            ),
        )
        val disabled =
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = false,
                summaryTokenThresholdText = "0.70",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config,
        )
        assertTrue(disabled is ModelConfigInputPolicy.SummarySettingsResolution.Persist)
        assertFalse((disabled as ModelConfigInputPolicy.SummarySettingsResolution.Persist).enableSummary)
        assertEquals(
            ModelConfigInputPolicy.SummarySettingsResolution.NoOp,
            ModelConfigInputPolicy.resolveSummarySettings(
                enableSummary = false,
                summaryTokenThresholdText = "0.70",
                enableSummaryByMessageCount = false,
                summaryMessageCountThresholdText = "16",
                useAbsoluteSummaryThreshold = false,
                summaryTokenLimitText = "240",
                current = config.copy(enableSummary = false),
            ),
        )
    }
}
