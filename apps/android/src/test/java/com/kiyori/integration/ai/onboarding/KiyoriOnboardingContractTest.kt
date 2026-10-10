package com.kiyori.integration.ai.onboarding

import androidx.compose.ui.text.style.TextAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriOnboardingContractTest {
    @Test
    fun `all four introduction eyebrows align their titles to the start`() {
        assertEquals(TextAlign.Center, resolveKiyoriOnboardingTitleAlignment(eyebrow = null))
        listOf("Kiyori", "内容工作台", "你的 AI 助手", "本地工作区").forEach {
            assertEquals(TextAlign.Start, resolveKiyoriOnboardingTitleAlignment(eyebrow = it))
        }
    }

    @Test
    fun `ordinary navigation only moves one page and rejects precomposed page callbacks`() {
        KiyoriOnboardingStep.entries.forEach { current ->
            KiyoriOnboardingStep.entries.forEach { target ->
                assertEquals(
                    kotlin.math.abs(target.ordinal - current.ordinal) == 1,
                    canNavigateKiyoriOnboarding(current, target, true, false),
                )
                KiyoriOnboardingStep.entries.filter { it != current }.forEach { source ->
                    assertFalse(canNavigateKiyoriOnboarding(
                        current, target, true, false, sourceStep = source,
                    ))
                }
            }
        }
    }

    @Test
    fun `only explicit skip from an introduction may jump forward to agreement`() {
        KiyoriOnboardingStep.entries.forEach { current ->
            KiyoriOnboardingStep.entries.forEach { target ->
                assertEquals(
                    current.ordinal < 4 && target == KiyoriOnboardingStep.AGREEMENT,
                    canNavigateKiyoriOnboarding(current, target, false, false, skipIntroduction = true),
                )
            }
        }
    }

    @Test
    fun `valid tap remains allowed after release and completion`() {
        val gesture = KiyoriOnboardingTapGesture()
        assertTrue(gesture.allowsClick)
        gesture.begin()
        assertFalse(gesture.allowsClick)
        gesture.update(3f, 8f, singlePointer = true, pressed = false)
        assertTrue(gesture.allowsClick)
        gesture.end()
        assertTrue(gesture.allowsClick)
    }

    @Test
    fun `dragging back into button and lifting an extra finger never revive a tap`() {
        val gesture = KiyoriOnboardingTapGesture()
        gesture.begin()
        gesture.update(20f, 8f, singlePointer = true, pressed = true)
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertFalse(gesture.allowsClick)
        gesture.end()
        gesture.begin()
        gesture.update(0f, 8f, singlePointer = false, pressed = true)
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertFalse(gesture.allowsClick)
        gesture.end()
        gesture.begin()
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertTrue(gesture.allowsClick)
    }

    @Test
    fun `touch that starts during navigation cannot turn into skip after scrolling stops`() {
        val gesture = KiyoriOnboardingTapGesture()
        gesture.begin(allowed = false)
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertFalse(gesture.allowsClick)
        gesture.end()
        assertFalse(gesture.allowsClick)
    }

    @Test
    fun `cancelled release cannot become a delayed click after final pass ends`() {
        val gesture = KiyoriOnboardingTapGesture()
        gesture.begin()
        gesture.update(32f, 8f, singlePointer = true, pressed = true)
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertFalse(gesture.allowsClick)
        gesture.end()
        // 原缺陷：end 恢复 tracking=false 后，异步 onClick 再读取会变成 true。
        assertFalse(gesture.allowsClick)
        gesture.begin()
        gesture.update(0f, 8f, singlePointer = true, pressed = false)
        assertTrue(gesture.allowsClick)
    }

    @Test
    fun `onboarding steps form one strict forward and backward sequence`() {
        assertEquals(
            KiyoriOnboardingStep.BROWSER_AND_MEDIA,
            nextKiyoriOnboardingStep(KiyoriOnboardingStep.WELCOME),
        )
        assertEquals(
            KiyoriOnboardingStep.WELCOME,
            previousKiyoriOnboardingStep(KiyoriOnboardingStep.BROWSER_AND_MEDIA),
        )
        assertNull(nextKiyoriOnboardingStep(KiyoriOnboardingStep.PERMISSIONS))
        assertNull(previousKiyoriOnboardingStep(KiyoriOnboardingStep.WELCOME))
    }

    @Test
    fun `every new reading session begins at welcome`() {
        assertEquals(KiyoriOnboardingStep.WELCOME, resolveInitialKiyoriOnboardingStep())
    }

    @Test
    fun `permission authorization locks native pager input`() {
        assertFalse(shouldEnableKiyoriOnboardingPagerInput(interactionLocked = true))
    }

    @Test
    fun `agreement is the last reachable page until accepted without disabling reverse drag`() {
        assertEquals(5, kiyoriOnboardingPageCount(agreementAccepted = false))
        assertEquals(6, kiyoriOnboardingPageCount(agreementAccepted = true))
        assertTrue(shouldEnableKiyoriOnboardingPagerInput(interactionLocked = false))
        assertTrue(canNavigateKiyoriOnboarding(
            KiyoriOnboardingStep.AGREEMENT, KiyoriOnboardingStep.FILES_AND_TOOLS, false, false,
        ))
        assertFalse(canNavigateKiyoriOnboarding(
            KiyoriOnboardingStep.AGREEMENT, KiyoriOnboardingStep.PERMISSIONS, false, false,
        ))
        assertTrue(canNavigateKiyoriOnboarding(
            KiyoriOnboardingStep.AGREEMENT, KiyoriOnboardingStep.PERMISSIONS, true, false,
        ))
    }

    @Test
    fun `lost pointer consumed motion boundary exit and navigation cancel until next down`() {
        listOf("pointer", "consumed", "bounds", "navigation").forEach { reason ->
            val gesture = KiyoriOnboardingTapGesture()
            gesture.begin()
            gesture.update(0f, 8f, singlePointer = reason != "pointer", pressed = true,
                inBounds = reason != "bounds", consumed = reason == "consumed", allowed = reason != "navigation")
            gesture.update(0f, 8f, singlePointer = true, pressed = false)
            gesture.end()
            assertFalse(reason, gesture.allowsClick)
            gesture.begin()
            gesture.update(0f, 8f, singlePointer = true, pressed = false)
            assertTrue(reason, gesture.allowsClick)
        }
    }

    @Test
    fun `disposing a pressed gesture cannot dispatch a delayed click`() {
        val gesture = KiyoriOnboardingTapGesture()
        gesture.begin()
        gesture.end()
        assertFalse(gesture.allowsClick)
    }

    @Test
    fun `review and first run both authorize a nonempty selection before finishing`() {
        assertFalse(shouldAuthorizeKiyoriOnboardingSelection(0))
        (1..KiyoriPermissionId.entries.size).forEach { count ->
            assertTrue(shouldAuthorizeKiyoriOnboardingSelection(count))
        }
    }

    @Test
    fun `busy navigation and authorization reject all button destinations including skip`() {
        KiyoriOnboardingStep.entries.forEach { current ->
            KiyoriOnboardingStep.entries.forEach { target ->
                assertFalse(canNavigateKiyoriOnboarding(current, target, true, true))
            }
            assertFalse(canNavigateKiyoriOnboarding(current, current, true, false))
        }
    }

    @Test
    fun `permission snapshot counts only actionable incomplete states`() {
        val statuses =
            KiyoriPermissionId.entries.associateWith {
                KiyoriPermissionStatus.GRANTED
            }.toMutableMap()
        statuses[KiyoriPermissionId.LOCATION] = KiyoriPermissionStatus.PARTIAL
        statuses[KiyoriPermissionId.SHIZUKU] = KiyoriPermissionStatus.REQUIRES_SETUP
        statuses[KiyoriPermissionId.SCREEN_CAPTURE] = KiyoriPermissionStatus.ON_DEMAND
        val snapshot = KiyoriPermissionSnapshot(statuses)

        assertFalse(snapshot.isComplete)
        assertEquals(
            listOf(
                KiyoriPermissionId.LOCATION,
                KiyoriPermissionId.SHIZUKU,
            ),
            snapshot.actionableIncomplete,
        )
        assertEquals(
            listOf(
                KiyoriPermissionId.LOCATION,
                KiyoriPermissionId.SHIZUKU,
            ),
            snapshot.selectable,
        )
    }

    @Test
    fun `first-run permission contract excludes unused exact alarm access`() {
        assertFalse(KiyoriPermissionId.entries.any { it.name == "EXACT_ALARM" })
    }

    @Test
    fun `granted not applicable and on demand statuses form a complete snapshot`() {
        val statuses =
            KiyoriPermissionId.entries.associateWith { permissionId ->
                when (permissionId) {
                    KiyoriPermissionId.LEGACY_STORAGE ->
                        KiyoriPermissionStatus.NOT_APPLICABLE

                    KiyoriPermissionId.SCREEN_CAPTURE ->
                        KiyoriPermissionStatus.ON_DEMAND

                    else -> KiyoriPermissionStatus.GRANTED
                }
            }
        val snapshot = KiyoriPermissionSnapshot(statuses)

        assertTrue(snapshot.isComplete)
        assertTrue(snapshot.actionableIncomplete.isEmpty())
        assertEquals(snapshot.totalCount, snapshot.completedCount)
    }

    @Test
    fun `permission selection keeps only currently actionable items`() {
        val statuses =
            KiyoriPermissionId.entries.associateWith {
                KiyoriPermissionStatus.GRANTED
            }.toMutableMap()
        statuses[KiyoriPermissionId.MICROPHONE] =
            KiyoriPermissionStatus.NOT_GRANTED
        statuses[KiyoriPermissionId.SHIZUKU] =
            KiyoriPermissionStatus.REQUIRES_SETUP
        statuses[KiyoriPermissionId.SCREEN_CAPTURE] =
            KiyoriPermissionStatus.ON_DEMAND
        val snapshot = KiyoriPermissionSnapshot(statuses)

        assertEquals(
            linkedSetOf(
                KiyoriPermissionId.MICROPHONE,
                KiyoriPermissionId.SHIZUKU,
            ),
            sanitizeKiyoriPermissionSelection(
                snapshot = snapshot,
                selectedPermissionIds =
                    setOf(
                        KiyoriPermissionId.NOTIFICATIONS,
                        KiyoriPermissionId.MICROPHONE,
                        KiyoriPermissionId.SHIZUKU,
                        KiyoriPermissionId.SCREEN_CAPTURE,
                    ),
            ),
        )
    }

    @Test
    fun `restricted settings is processed before other selected permissions`() {
        assertEquals(
            listOf(
                KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS,
                KiyoriPermissionId.CAMERA,
                KiyoriPermissionId.SHIZUKU,
            ),
            orderKiyoriPermissionIdsForAuthorization(
                listOf(
                    KiyoriPermissionId.CAMERA,
                    KiyoriPermissionId.SHIZUKU,
                    KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS,
                ),
            ),
        )
    }

    @Test
    fun `first run and Settings share one complete permission catalog`() {
        val permissionIds =
            kiyoriPermissionGroups.flatMap(KiyoriPermissionGroupSpec::permissionIds)

        assertEquals(
            listOf(
                KiyoriPermissionGroupId.DAILY,
                KiyoriPermissionGroupId.FILES_AND_BACKGROUND,
                KiyoriPermissionGroupId.DEVICE_INTEGRATION,
                KiyoriPermissionGroupId.SENSITIVE_DATA,
                KiyoriPermissionGroupId.ADVANCED_CAPABILITIES,
            ),
            kiyoriPermissionGroups.map(KiyoriPermissionGroupSpec::id),
        )
        assertEquals(KiyoriPermissionId.entries.toSet(), permissionIds.toSet())
        assertEquals(23, permissionIds.size)
        assertEquals(KiyoriPermissionId.entries.size, permissionIds.toSet().size)
        assertTrue(
            kiyoriPermissionGroups.all { group ->
                group.title.isNotBlank() &&
                    group.description.isNotBlank() &&
                    group.permissionIds.isNotEmpty()
            },
        )
    }

    @Test
    fun `permission actions keep runtime system and advanced capabilities explicit`() {
        assertEquals(
            KiyoriPermissionActionKind.REQUEST_RUNTIME,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.CAMERA,
                status = KiyoriPermissionStatus.NOT_GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.NONE,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.READ_INSTALLED_APPS,
                status = KiyoriPermissionStatus.GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS,
                status = KiyoriPermissionStatus.REQUIRES_SETUP,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.CAMERA,
                status = KiyoriPermissionStatus.GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.OVERLAY,
                status = KiyoriPermissionStatus.NOT_GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.ACCESSIBILITY,
                status = KiyoriPermissionStatus.REQUIRES_SETUP,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.CONFIGURE_SHIZUKU,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.SHIZUKU,
                status = KiyoriPermissionStatus.NOT_GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.REQUEST_ROOT,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.ROOT,
                status = KiyoriPermissionStatus.NOT_GRANTED,
            ),
        )
        assertEquals(
            KiyoriPermissionActionKind.NONE,
            resolveKiyoriPermissionAction(
                permissionId = KiyoriPermissionId.SCREEN_CAPTURE,
                status = KiyoriPermissionStatus.ON_DEMAND,
            ),
        )
    }

    @Test
    fun `permission summary separates ready pending and on demand states`() {
        val statuses =
            KiyoriPermissionId.entries.associateWith {
                KiyoriPermissionStatus.GRANTED
            }.toMutableMap()
        statuses[KiyoriPermissionId.CAMERA] = KiyoriPermissionStatus.NOT_GRANTED
        statuses[KiyoriPermissionId.LEGACY_STORAGE] =
            KiyoriPermissionStatus.NOT_APPLICABLE
        statuses[KiyoriPermissionId.SCREEN_CAPTURE] =
            KiyoriPermissionStatus.ON_DEMAND

        val summary =
            summarizeKiyoriPermissions(
                KiyoriPermissionSnapshot(statuses),
            )

        assertEquals(20, summary.readyCount)
        assertEquals(1, summary.actionRequiredCount)
        assertEquals(1, summary.onDemandCount)
        assertEquals(KiyoriPermissionId.entries.size, summary.totalCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `permission snapshot rejects a missing status`() {
        val statuses =
            KiyoriPermissionId.entries
                .dropLast(1)
                .associateWith { KiyoriPermissionStatus.GRANTED }
        KiyoriPermissionSnapshot(statuses)
    }

    @Test
    fun `only activity based actions can finish on lifecycle resume`() {
        assertFalse(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.REQUEST_ROOT, KiyoriPermissionStatus.NOT_GRANTED))
        assertFalse(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.REQUEST_RUNTIME, KiyoriPermissionStatus.NOT_GRANTED))
        assertFalse(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.CONFIGURE_SHIZUKU, KiyoriPermissionStatus.NOT_GRANTED))
        assertTrue(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.CONFIGURE_SHIZUKU, KiyoriPermissionStatus.REQUIRES_SETUP))
        assertTrue(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY, KiyoriPermissionStatus.REQUIRES_SETUP))
        assertTrue(kiyoriPermissionReturnsViaActivity(
            KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS, KiyoriPermissionStatus.GRANTED))
    }

    @Test
    fun `notification and media shortcut preserves choice and uses legacy storage on old android`() {
        val statuses = KiyoriPermissionId.entries.associateWith { KiyoriPermissionStatus.NOT_GRANTED }.toMutableMap()
        statuses[KiyoriPermissionId.MEDIA] = KiyoriPermissionStatus.NOT_APPLICABLE
        statuses[KiyoriPermissionId.NOTIFICATIONS] = KiyoriPermissionStatus.NOT_APPLICABLE
        assertEquals(setOf(KiyoriPermissionId.LEGACY_STORAGE, KiyoriPermissionId.CAMERA),
            kiyoriNotificationAndMediaSelection(KiyoriPermissionSnapshot(statuses), setOf(KiyoriPermissionId.CAMERA)))
        statuses[KiyoriPermissionId.MEDIA] = KiyoriPermissionStatus.PARTIAL
        statuses[KiyoriPermissionId.NOTIFICATIONS] = KiyoriPermissionStatus.GRANTED
        assertEquals(setOf(KiyoriPermissionId.MEDIA, KiyoriPermissionId.CAMERA),
            kiyoriNotificationAndMediaSelection(KiyoriPermissionSnapshot(statuses), setOf(KiyoriPermissionId.CAMERA)))
    }

    @Test
    fun `select all excludes ready and per use permissions but includes partial and setup`() {
        val statuses = KiyoriPermissionId.entries.associateWith { KiyoriPermissionStatus.GRANTED }.toMutableMap()
        statuses[KiyoriPermissionId.MEDIA] = KiyoriPermissionStatus.PARTIAL
        statuses[KiyoriPermissionId.CAMERA] = KiyoriPermissionStatus.NOT_GRANTED
        statuses[KiyoriPermissionId.SHIZUKU] = KiyoriPermissionStatus.REQUIRES_SETUP
        statuses[KiyoriPermissionId.LEGACY_STORAGE] = KiyoriPermissionStatus.NOT_APPLICABLE
        statuses[KiyoriPermissionId.SCREEN_CAPTURE] = KiyoriPermissionStatus.ON_DEMAND
        val snapshot = KiyoriPermissionSnapshot(statuses)
        assertEquals(setOf(KiyoriPermissionId.MEDIA, KiyoriPermissionId.CAMERA, KiyoriPermissionId.SHIZUKU),
            snapshot.selectable.toSet())
        assertEquals(emptySet<KiyoriPermissionId>(),
            KiyoriPermissionSnapshot(statuses.mapValues { KiyoriPermissionStatus.GRANTED }).selectable.toSet())
    }

    @Test
    fun `permission summary partitions all statuses without counting partial grants as ready`() {
        val snapshot = KiyoriPermissionSnapshot(KiyoriPermissionId.entries.associateWith {
            KiyoriPermissionStatus.entries[it.ordinal % KiyoriPermissionStatus.entries.size]
        })
        val summary = summarizeKiyoriPermissions(snapshot)
        assertEquals(snapshot.totalCount, summary.readyCount + summary.actionRequiredCount +
            summary.onDemandCount + summary.notApplicableCount)
        assertEquals(snapshot.statuses.values.count { it == KiyoriPermissionStatus.GRANTED }, summary.readyCount)
        assertTrue(snapshot.selectable.all { snapshot.status(it) != KiyoriPermissionStatus.ON_DEMAND })
    }
}
