package com.kiyori.integration.ai.onboarding

import com.kiyori.data.preferences.AgreementPreferences
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriStartupExperienceSurfaceTest {
    @Test
    fun `sixteen feature descriptions have exactly two complete short lines and unique titles`() {
        val strings = repositoryFile("apps/android/src/main/res/values/strings_onboarding_redesign.xml").readText()
        val cards = Regex("<string name=\"onb_card_([^\"]+)_(title|line1|line2)\"[^>]*>([^<]+)</string>")
            .findAll(strings).toList()
        assertEquals(16, cards.count { it.groupValues[2] == "title" })
        assertEquals(16, cards.count { it.groupValues[2] == "line1" })
        assertEquals(16, cards.count { it.groupValues[2] == "line2" })
        assertEquals(16, cards.filter { it.groupValues[2] == "title" }.map { it.groupValues[3] }.toSet().size)
        cards.filter { it.groupValues[2] != "title" }.forEach { card ->
            assertTrue(card.value, card.groupValues[3].isNotBlank() && card.groupValues[3].length <= 16)
        }

        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val orderedTitles = listOf(
            "browser", "ai", "miniapp", "files",
            "adblock", "download", "video", "music",
            "model", "voice", "memory", "toolbox",
            "terminal", "workflow", "theme", "backup",
        )
        assertEquals(
            orderedTitles,
            cards.filter { it.groupValues[2] == "title" }.map { it.groupValues[1] },
        )
        orderedTitles.forEach { id -> assertTrue(id, source.contains("onb_card_${id}_title")) }
        assertEquals(3, Regex("badge = stringResource\\(R.string.onb_badge_setup\\)").findAll(source).count())
        assertFalse(source.contains("onb_badge_wip"))
        assertFalse(strings.contains("逐步完善"))
        assertTrue(source.contains("icon = KiyoriActionIcons.aiAssistant"))
        assertFalse(source.contains("icon = Icons.Default.SmartToy"))
    }

    @Test
    fun `onboarding uses shared light dark colors and retains reference geometry`() {
        val design = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingDesign.kt",
        ).readText()
        listOf(
            "resolveKiyoriColorScheme(isDark)", "resolveKiyoriSettingsColors(isDark)",
            "background = settings.pageBackground", "surface = settings.cardBackground", "primary = scheme.primary",
            "TopBarHeight = 48", "ProgressHeight = 4", "ProgressGap = 6", "MapHeight = 104",
            "CardRadius = 14", "CardMinHeight = 122", "PrimaryButtonHeight = 50",
            "PrimaryButtonRadius = 14",
        ).forEach { token -> assertTrue(token, design.contains(token)) }
        for (dark in listOf(false, true)) {
            val actual = resolveKiyoriOnboardingColors(dark)
            org.junit.Assert.assertEquals(com.kiyori.design.theme.resolveKiyoriColorScheme(dark).primary, actual.primary)
            org.junit.Assert.assertEquals(com.kiyori.design.theme.resolveKiyoriSettingsColors(dark).pageBackground, actual.background)
        }
    }

    @Test
    fun `first run and review create a welcome pager without persisted page restoration`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val pager = source.substringAfter("val pagerState =").substringBefore("val pagerScope")
        assertTrue(pager.contains("currentPage = resolveInitialKiyoriOnboardingStep().ordinal"))
        assertFalse(pager.contains("rememberPagerState("))
        assertFalse(source.contains("preferences.readCurrentStep()"))
        assertFalse(source.contains("preferences.saveCurrentStep("))
        assertTrue(source.contains("pageStateHolder.SaveableStateProvider(\"onboarding_pages\")"))
        assertFalse(source.contains("System.currentTimeMillis()"))
        assertFalse(source.contains("enabled = !navigationBusy"))
        assertFalse(source.contains("navigationEnabled = !navigationBusy"))

        val preferences = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingPreferences.kt",
        ).readText()
        assertTrue(preferences.contains("fun hasSelectedPermissionChoice()"))
        assertTrue(preferences.contains("preferences.contains(KEY_SELECTED_PERMISSIONS)"))
        assertTrue(source.contains("preferences.hasSelectedPermissionChoice()"))
        assertTrue(source.contains("kiyoriNotificationAndMediaSelection(initialPermissionSnapshot)"))
    }

    @Test
    fun `startup legal and plugin surfaces consume safe drawing insets`() {
        val agreementSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/agreement/screens/KiyoriAgreementScreen.kt",
            ).readText()
        val confirmationBlock =
            agreementSource
                .substringAfter("internal fun KiyoriAgreementConfirmationScreen(")
                .substringBefore("internal fun KiyoriAgreementSummary(")
        assertTrue(
            confirmationBlock.contains(
                ".windowInsetsPadding(WindowInsets.safeDrawing)",
            ),
        )

        val onboardingSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
            ).readText()
        assertTrue(
            onboardingSource.contains(
                ".windowInsetsPadding(WindowInsets.safeDrawing)",
            ),
        )

        val pluginSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/startup/screens/PluginLoadingScreen.kt",
            ).readText()
        assertTrue(
            pluginSource.contains(
                ".windowInsetsPadding(WindowInsets.safeDrawing)",
            ),
        )
        assertTrue(pluginSource.contains("R.string.plugin_collapse"))
    }

    @Test
    fun `first run renders the shared grouped catalog with individual permission selection`() {
        val onboardingSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
            ).readText()
        val permissionPageBlock =
            onboardingSource.substringAfter("private fun KiyoriPermissionAuthorizationPage(")

        assertTrue(permissionPageBlock.contains("kiyoriPermissionGroups.forEach"))
        assertTrue(permissionPageBlock.contains("group.permissionIds.forEach"))
        assertTrue(permissionPageBlock.contains("onSelectAll"))
        assertFalse(permissionPageBlock.contains("PermissionOverviewMetric"))
        assertTrue(permissionPageBlock.contains("snapshot.selectable.any { it !in selectedPermissionIds }"))
        assertTrue(permissionPageBlock.contains("R.string.onb_p6_summary"))
        assertTrue(permissionPageBlock.contains("autoExpandWhenSelected = false"))
        assertTrue(permissionPageBlock.contains("onClearSelection"))

        val defaultStrings =
            repositoryFile("apps/android/src/main/res/values/strings_onboarding_redesign.xml").readText()
        assertTrue(defaultStrings.contains("name=\"onb_p6_chip_none\""))
        assertTrue(permissionPageBlock.contains("R.string.onb_p6_chip_none"))
        assertTrue(permissionPageBlock.contains("enabled = !authorizationActive && navigationEnabled && selectedCount > 0"))
        assertTrue(permissionPageBlock.contains("KiyoriPermissionSummaryCard(snapshot = snapshot)"))
        assertTrue(permissionPageBlock.contains("KiyoriPermissionItem("))
        assertFalse(permissionPageBlock.contains("PermissionPreviewRow("))
    }

    @Test
    fun `review uses a modal window rather than consuming child gestures`() {
        val shell = repositoryFile("apps/android/src/main/java/com/kiyori/app/shell/KiyoriAppShell.kt").readText()
        val review = shell.substringAfter("KiyoriSettingsRoute.ONBOARDING_REVIEW ->")
            .substringBefore("KiyoriSettingsRoute.AGREEMENT ->")
        assertTrue(review.contains("startFromBeginning = true"))
        assertTrue(review.contains("onExitReview = { onStateChange(state.closeSettingsRoute()) }"))
        assertFalse(review.contains(".pointerInput("))
        assertFalse(review.contains(".consume()"))
        val screen = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val presentation = screen.substringAfter("private fun KiyoriOnboardingPresentation(")
            .substringBefore("private fun OnboardingProgressHeader(")
        assertTrue(presentation.contains("Dialog("))
        assertTrue(presentation.contains("dismissOnClickOutside = false"))
        assertTrue(presentation.contains("dismissOnBackPress = true"))
        assertTrue(presentation.contains("onDismissRequest = onBack"))
    }

    @Test
    fun `six pages share a fixed header and one native swipe owner`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val header = source.substringAfter("private fun OnboardingProgressHeader(")
            .substringBefore("private val KiyoriOnboardingStep.onboardingLabelResId")
        assertTrue(header.contains(".height(KiyoriOnboardingMetrics.TopBarHeight.dp)"))
        assertTrue(header.contains(".size(48.dp)"))
        assertFalse(source.contains("detectHorizontalDragGestures"))
        assertTrue(source.contains("pageCount = { kiyoriOnboardingPageCount(agreementAcceptedState) }"))
        assertTrue(source.contains("finally {\n                navigationInFlight = false"))
    }

    @Test
    fun `drag cancellation reaches native clickable before release without blocking accessibility`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val modifier = source.substringAfter("private fun Modifier.onboardingTapOnly(")
            .substringBefore("private val KiyoriOnboardingStep.onboardingLabelResId")
        assertTrue(modifier.contains("it.previousPressed && !it.pressed"))
        assertTrue(modifier.indexOf("it.consume()") < modifier.indexOf("awaitPointerEvent(PointerEventPass.Final)"))
        assertFalse(source.contains("onClick = { if (gesture.allowsClick)"))
        assertTrue(source.contains("KiyoriOnboardingAgreementPage("))
        assertTrue(source.contains(".onboardingTapOnly(canStartTap)"))
    }

    @Test
    fun `agreement structure and shared permission catalog avoid false permission claims`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val strings = repositoryFile("apps/android/src/main/res/values/strings_onboarding_redesign.xml").readText()
        val manifest = repositoryFile("apps/android/src/main/AndroidManifest.xml").readText()

        listOf(
            "AgreementNotice()", "AgreementDocumentCard(", "AgreementPreferences.CURRENT_AGREEMENT_VERSION",
            "userAgreementRead = true", "privacyPolicyRead = true", "showAgreementExitConfirmation = true",
            "KiyoriPermissionSummaryCard(", "kiyoriNotificationAndMediaSelection(",
            "KiyoriPermissionItem(",
        ).forEach { contract -> assertTrue(contract, source.contains(contract)) }
        assertTrue(strings.contains("onb_p5_point1_title"))
        assertTrue(strings.contains("勾选只表示本次选择，不代表已授权"))
        assertFalse(strings.contains("Kiyori 不申请定位、通讯录、短信与通话记录"))
        assertFalse(manifest.contains("android.permission.READ_MEDIA_IMAGES"))
    }

    @Test
    fun `all widths and font sizes retain two by two cards and complete text`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val cards = source.substringAfter("private fun OnboardingFeatureGrid(")
            .substringBefore("private fun KiyoriWelcomePage(")
        assertTrue(cards.contains("val columns = 2"))
        assertFalse(cards.contains("fontScale"))
        assertFalse(cards.contains("showSecondLine"))
        assertFalse(cards.contains("fittedStyle"))
        assertFalse(cards.contains("maxLines ="))
        assertFalse(cards.contains("softWrap = false"))
        assertTrue(cards.contains("semantics(mergeDescendants = true)"))
        assertTrue(source.contains(".heightIn(min = KiyoriOnboardingMetrics.PrimaryButtonHeight.dp)"))
    }

    @Test
    fun `skip has a single touch dispatcher and checks batched movement before clicking`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val skip = source.substringAfter("private fun Modifier.onboardingSkipTap(")
            .substringBefore("private fun Modifier.onboardingTapOnly(")
        assertTrue(skip.contains("pointerInput(step, enabled, interactionSource)"))
        assertTrue(skip.contains("down.consume()"))
        assertTrue(skip.contains("it.historical"))
        assertTrue(skip.contains("positions.all(::inBounds)"))
        assertTrue(skip.contains("consumed = event.changes.any { it.isConsumed }"))
        assertTrue(skip.contains("clicked = gesture.allowsClick"))
        assertTrue(skip.contains("if (clicked) onTap()"))
        val permissionActions = source.substringAfter("val canContinue = authorizationActive")
            .substringBefore("private fun OnboardingChoiceChip(")
        assertTrue(permissionActions.contains("shouldAuthorizeKiyoriOnboardingSelection(selectedCount) -> onAuthorize"))
        assertFalse(permissionActions.substringBefore("TextButton(").contains("reviewing -> onFinish"))
    }

    @Test
    fun `system permission returns do not complete onboarding or dispatch another request automatically`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/integration/ai/onboarding/KiyoriOnboardingScreen.kt",
        ).readText()
        val queue = source.substringAfter("LaunchedEffect(\n        authorizationActive,")
            .substringBefore("fun startAuthorization()")
        assertTrue(queue.contains("authorizationNeedsContinue"))
        assertFalse(queue.contains("completeOnboarding()"))
        assertTrue(source.contains("onStopAuthorization = ::stopAuthorization"))
        assertTrue(source.contains("generation != authorizationGeneration"))
        assertTrue(source.contains("if (!startFromBeginning) preferences.complete()"))
    }

    @Test
    fun `legal body version is formatted from the agreement owner`() {
        val agreementSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/agreement/screens/KiyoriAgreementScreen.kt",
            ).readText()
        assertTrue(
            agreementSource.contains(
                "AgreementPreferences.CURRENT_AGREEMENT_VERSION",
            ),
        )
        assertTrue(agreementSource.contains("document.contentResId to"))

        val defaultStrings =
            repositoryFile("apps/android/src/main/res/values/strings_legal_documents.xml").readText()
        val legalBodyBlock =
            defaultStrings
                .substringAfter("kiyori_onboarding_user_agreement_content")
                .substringBefore("kiyori_onboarding_legal_documents_title")
        assertEquals(2, legalBodyBlock.countOccurrences("%1\$s"))
        assertFalse(
            legalBodyBlock.contains(
                AgreementPreferences.CURRENT_AGREEMENT_VERSION,
            ),
        )
    }

    @Test
    fun `media copy matches the declared runtime permission scope`() {
        val manifest = repositoryFile("apps/android/src/main/AndroidManifest.xml").readText()
        assertFalse(manifest.contains("android.permission.READ_MEDIA_IMAGES"))

        val defaultStrings =
            repositoryFile("apps/android/src/main/res/values/strings.xml").readText()
        val mediaCopy =
            defaultStrings
                .substringAfter("kiyori_onboarding_permission_media_title")
                .substringBefore("kiyori_onboarding_permission_camera_title")
        assertTrue(mediaCopy.contains("视频与音频"))
        assertTrue(mediaCopy.contains("系统文件选择器按次选择"))
        assertFalse(mediaCopy.contains("照片、视频与音频"))
    }

    private fun String.countOccurrences(value: String): Int =
        windowed(size = value.length, step = 1, partialWindows = false)
            .count { candidate -> candidate == value }

    private fun repositoryFile(relativePath: String): File {
        var current: File? =
            File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        while (current != null) {
            val candidate = File(current, relativePath)
            if (candidate.isFile) {
                return candidate
            }
            current = current.parentFile
        }
        error("Unable to locate repository file: $relativePath")
    }
}
