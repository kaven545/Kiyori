from __future__ import annotations

import hashlib
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
EXPECTED_SHADER_HASHES = {
    "Anime4K_AutoDownscalePre_x2.glsl":
        "9141668ced0b26512253e6396e805820716f35b57c92950d9da489f8b96a7ba4",
    "Anime4K_AutoDownscalePre_x4.glsl":
        "dadb7b713cfa1d810c55b5deff616072f3390e546fed1e6a54f80ea555f7b95d",
    "Anime4K_Clamp_Highlights.glsl":
        "8c5fb67c76bed3021f8a27b050c3b97a6ac1b284f9ce91c04189015c354c0217",
    "Anime4K_Restore_CNN_M.glsl":
        "dd515c307d97d8e5c809f263dd94174cc5667b8c1299082cdff14e6ddfc8d4bc",
    "Anime4K_Restore_CNN_S.glsl":
        "fca48f8322be4c7c5b14393a6eb6d733bbefffea0ca29694cb6c4b0335dad5ce",
    "Anime4K_Restore_CNN_Soft_M.glsl":
        "df1cdc360d6fbfd51b6d6deec99aefb747d0de72cc1c0ff271cd48758a6a0c5a",
    "Anime4K_Restore_CNN_Soft_S.glsl":
        "17fe08df911bd7ae67235da8076701d51647a5fcacab8f1f1f042a1a85f0bb50",
    "Anime4K_Upscale_CNN_x2_M.glsl":
        "249dc3be467f556ed3361deea79f42bac1ae57456c22588c2cc3c2ee8808909c",
    "Anime4K_Upscale_CNN_x2_S.glsl":
        "90b65a4f36950852a34e5f12beb179fafed59fa8d911887e0f5f184337998edf",
    "Anime4K_Upscale_Denoise_CNN_x2_M.glsl":
        "ca51390eabca94ed3e1d9b40dc15b34045cc966f232ba9490ae0b4c1834d94f6",
    "Kiyori_CAS_Detail.glsl":
        "e4c2126e552cbda99a59b13582951e794cab2e3f70dc616035ce8b8eb9dd24c9",
    "Kiyori_Chroma_Guided_Edge.glsl":
        "3585c8fbc2cc04111d541762d1ece047b5b783d9308cb8b7165c8a2b6c99cd32",
    "Kiyori_Deband_Dering.glsl":
        "0f0f26de0f68bb7782953b737350234e90e09b8dfb0a8339cfa2b6e7d038f091",
    "Kiyori_FSR_EASU.glsl":
        "7aca90b8b391b265a87eb94b12186864d88d361347c3bbc7266cea1a717ca12e",
    "Kiyori_FSR_RCAS.glsl":
        "a89a27874886b8a99bfbed60778f99953497e5a599b4d011d118de87bad97676",
    "Kiyori_SSim_Cinema.glsl":
        "42f1f2df77b875a2b0e01b006ec41eff7efe023988e093b2a01c785dd7bcd80a",
}
EXPECTED_SHADER_LICENSE_MARKERS = {
    "Anime4K_AutoDownscalePre_x2.glsl": b"released into the public domain",
    "Anime4K_AutoDownscalePre_x4.glsl": b"released into the public domain",
    **{
        file_name: b"// MIT License"
        for file_name in EXPECTED_SHADER_HASHES
        if file_name.startswith("Anime4K_") and not file_name.startswith("Anime4K_AutoDownscalePre_")
    },
    **{
        file_name: b"(MIT License)"
        for file_name in EXPECTED_SHADER_HASHES
        if file_name.startswith("Kiyori_")
    },
}
class PlayerAssetsTest(unittest.TestCase):
    def test_video_view_intent_is_owned_by_main_and_delegated_to_player(self) -> None:
        manifest = ET.parse(REPO_ROOT / "apps/android" / "src" / "main" / "AndroidManifest.xml")
        activities = manifest.getroot().find("application").findall("activity")
        by_name = {activity.attrib[ANDROID + "name"]: activity for activity in activities}
        player = by_name[".ui.features.player.PlayerActivity"]
        main = by_name[".ui.main.MainActivity"]

        def view_filters(activity: ET.Element) -> list[ET.Element]:
            return [
                intent_filter
                for intent_filter in activity.findall("intent-filter")
                if any(
                    action.attrib.get(ANDROID + "name") == "android.intent.action.VIEW"
                    for action in intent_filter.findall("action")
                )
            ]

        player_mime_types = {
            data.attrib[ANDROID + "mimeType"]
            for intent_filter in view_filters(player)
            for data in intent_filter.findall("data")
            if ANDROID + "mimeType" in data.attrib
        }
        main_mime_types = {
            data.attrib[ANDROID + "mimeType"]
            for intent_filter in view_filters(main)
            for data in intent_filter.findall("data")
            if ANDROID + "mimeType" in data.attrib
        }

        self.assertEqual(set(), player_mime_types)
        self.assertIn("video/*", main_mime_types)
        self.assertIn("audio/*", main_mime_types)
        self.assertIn("*/*", main_mime_types)

    def test_renderx_sample_launcher_is_removed_at_manifest_merge_boundary(self) -> None:
        manifest = ET.parse(REPO_ROOT / "apps/android" / "src" / "main" / "AndroidManifest.xml")
        activities = manifest.getroot().find("application").findall("activity")
        by_name = {activity.attrib[ANDROID + "name"]: activity for activity in activities}
        removal = by_name["live.pw.renderX.LatexView"]
        self.assertEqual("remove", removal.attrib[TOOLS + "node"])
        self.assertEqual("MissingClass", removal.attrib[TOOLS + "ignore"])

        build_script = (REPO_ROOT / "apps/android" / 'build.gradle.kts').read_text(encoding="utf-8")
        launcher_task = (
            REPO_ROOT
            / "buildSrc"
            / "src"
            / "main"
            / "kotlin"
            / "com"
            / "kiyori"
            / "buildlogic"
            / "tasks"
            / "VerifySingleDebugLauncherTask.kt"
        ).read_text(encoding="utf-8")
        self.assertIn("VerifySingleDebugLauncherTask", build_script)
        self.assertIn("verifySingleDebugLauncher", build_script)
        self.assertIn("SingleArtifact.MERGED_MANIFEST", build_script)
        self.assertIn(
            'listOf("com.ai.assistance.operit.ui.main.MainActivity")',
            launcher_task,
        )

    def test_anime4k_assets_are_fixed_upstream_sources(self) -> None:
        attributes = (REPO_ROOT / ".gitattributes").read_text(encoding="utf-8")
        self.assertIn(
            "apps/android/src/main/assets/shaders/*.glsl -text !eol -whitespace",
            attributes,
        )
        shader_root = REPO_ROOT / "apps/android" / "src" / "main" / "assets" / "shaders"
        actual_files = {path.name for path in shader_root.glob("*.glsl")}
        self.assertEqual(set(EXPECTED_SHADER_HASHES), actual_files)
        for file_name, expected_hash in EXPECTED_SHADER_HASHES.items():
            payload = (shader_root / file_name).read_bytes()
            self.assertIn(EXPECTED_SHADER_LICENSE_MARKERS[file_name], payload)
            self.assertEqual(expected_hash, hashlib.sha256(payload).hexdigest())

    def test_gradle_has_no_native_pick_first_packaging_selection(self) -> None:
        build_script = (REPO_ROOT / "apps/android" / 'build.gradle.kts').read_text(encoding="utf-8")
        jni_libs_block = build_script.split("jniLibs {", maxsplit=1)[1].split("}", maxsplit=1)[0]
        self.assertNotIn("pickFirsts", jni_libs_block)
        self.assertNotIn("pickFirst", jni_libs_block)
        self.assertIn('pickFirsts += "/META-INF/LICENSE.md"', build_script)
        self.assertIn(
            "ffmpegkit-maintained/ffmpeg@62b07bf097baf26b416c815aea514e05c9ad6d63",
            build_script,
        )
        self.assertIn(
            "FFmpeg@n9.0.1/bf1b838f2ab88b4f8fd83443325c782ea0e0f7fa",
            build_script,
        )
        self.assertIn("verifyPlayerNativeInputs", build_script)
        self.assertIn(
            "f52aca6f35c651be7aab55f2efe6b5f40180d1ebaeb1404cc446470bf8deb6a4",
            build_script,
        )
        self.assertIn(
            "7e6b4c20a93dfb3b90bc7f3c5d724cf657b70e2469ea4f2b1110396a8d345394",
            build_script,
        )
        self.assertNotIn(
            "fc983b7ed0c8b8be1938283fe94108dfdc593aa31608d55dd1ce119ae201c32c",
            build_script,
        )
        self.assertNotIn(
            "9a73f2a9f06161fb967de47d8eafde3269e78f844e18f8f557e532378640cc5e",
            build_script,
        )
        self.assertNotIn(
            "1a30a94226bf2157927ec6edbb20154f9a1c1c53580f59cf55efe46db87a5ab3",
            build_script,
        )
        self.assertIn("requireNativeZipAlignment", build_script)
        self.assertIn("LIBAVCODEC_63", build_script)
        self.assertIn("LIBAVUTIL_61", build_script)
        self.assertIn(
            "OpenH264@v2.6.0/652bdb7719f30b52b08e506645a7322ff1b2cc6f",
            build_script,
        )
        self.assertIn("8.1.7-kiyori-n9.0.1-r6", build_script)
        self.assertIn("--enable-libharfbuzz", build_script)
        self.assertIn("--enable-gpl", build_script)
        self.assertIn("res/raw/license_gplv3.txt", build_script)
        self.assertIn(
            'playerFfmpegRequiredFilterMarkers = listOf("drawtext", "eq", "boxblur")',
            build_script,
        )
        self.assertIn('implementation(files("libs/mpv-player-arm64.aar"))', build_script)
        self.assertIn(
            'implementation(files("libs/ffmpeg-kit-player-arm64.aar"))',
            build_script,
        )
        self.assertIn("verifyDebugPlayerRuntimePackaging", build_script)

    def test_mpv_binding_is_isolated_and_background_candidate_capture_uses_session_state(self) -> None:
        java_root = REPO_ROOT / "apps/android" / "src" / "main" / "java"
        mpv_import_owners = []
        for source in sorted([*java_root.rglob("*.kt"), *(java_root.parents[1] / "compatibility/java").rglob("*.kt")]):
            text = source.read_text(encoding="utf-8")
            if "`is`.xyz.mpv" in text or "is.xyz.mpv" in text:
                mpv_import_owners.append(source.relative_to(REPO_ROOT).as_posix())
        self.assertEqual(
            [
                'apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt'
            ],
            mpv_import_owners,
        )

        candidate_source = (
            REPO_ROOT / 'apps/android/src/main/java/com/kiyori/runtime/browser/browser/BrowserMediaCandidate.kt'
        ).read_text(encoding="utf-8")
        self.assertIn("session.appliedUserAgent", candidate_source)
        self.assertNotIn("session.webView.settings", candidate_source)
        self.assertNotIn("webView.settings", candidate_source)

    def test_mpv_core_initializes_before_android_surface_attach(self) -> None:
        player_root = (
            REPO_ROOT
            / "apps/android"
            / "src"
            / "main"
            / "java"
            / "com"
            / "ai"
            / "assistance"
            / "operit"
            / "core"
            / "player"
        )
        runtime_root = player_root / "runtime"
        engine_source = (REPO_ROOT / 'apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/MpvPlayerEngine.kt').read_text(encoding="utf-8")
        protocol_source = (REPO_ROOT / 'apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/PlayerRuntimeProtocolPolicy.kt').read_text(
            encoding="utf-8"
        )
        service_source = (REPO_ROOT / 'apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/PlayerRuntimeService.kt').read_text(
            encoding="utf-8"
        )
        network_source = (REPO_ROOT / 'apps/android/src/compatibility/java/com/ai/assistance/operit/core/player/runtime/PlayerNetworkSnapshot.kt').read_text(
            encoding="utf-8"
        )
        models_source = (REPO_ROOT / 'apps/android/src/main/java/com/kiyori/runtime/player/PlayerModels.kt').read_text(encoding="utf-8")
        session_source = (REPO_ROOT / 'apps/android/src/main/java/com/kiyori/runtime/player/PlayerSession.kt').read_text(encoding="utf-8")
        settings_page_source = (
            REPO_ROOT / 'apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriPlayerSettingsPage.kt'
        ).read_text(encoding="utf-8")
        initialize_body = engine_source[
            engine_source.index("fun initialize("):
            engine_source.index("fun load(")
        ]

        self.assertIn("MPVLib.init()", initialize_body)
        normal_log_level = 'setRequiredOption("msg-level", "all=warn,ffmpeg=info,demux=info")'
        self.assertIn(normal_log_level, initialize_body)
        self.assertLess(initialize_body.index(normal_log_level), initialize_body.index("MPVLib.init()"))
        self.assertIn("Utils.copyAssets(appContext)", initialize_body)
        self.assertIn('setRequiredOption("tls-ca-file", tlsCaFile.absolutePath)', initialize_body)
        self.assertIn('setRequiredOption("tls-verify", "yes")', initialize_body)
        self.assertIn('setRequiredOption("ytdl", "no")', initialize_body)
        self.assertIn("MPVLib.addLogObserver(this)", initialize_body)
        self.assertIn("clearStaleFullVideoCacheDirectories()", initialize_body)
        self.assertIn('requireRuntimeStringProperty("mpv-version")', engine_source)
        self.assertIn('requireRuntimeStringProperty("ffmpeg-version")', engine_source)
        self.assertIn('requireRuntimeStringArrayProperty("protocol-list")', engine_source)
        self.assertIn(
            'requireRuntimeStringArrayProperty("demuxer-lavf-list")',
            engine_source,
        )
        self.assertIn('MPVLib.getPropertyNode("decoder-list")', engine_source)
        self.assertIn(
            'MPVLib.getPropertyNode("option-info/hwdec")',
            engine_source,
        )
        self.assertIn("optionInfo.asMap()", engine_source)
        self.assertIn('optionMap["choices"]', engine_source)
        self.assertIn("PlayerRuntimeHardwareDecoderEvidence.CHOICES_ABSENT", engine_source)
        self.assertNotIn("option-info/hwdec/choices", engine_source)
        self.assertNotIn("MPVLib.attachSurface", initialize_body)
        self.assertNotIn('setRequiredOption("force-window", "yes")', initialize_body)
        self.assertIn("buildPlayerMpvHttpHeaderPlan(headers)", engine_source)
        self.assertIn("rangeOwner=mpv", engine_source)
        load_body = engine_source[
            engine_source.index("fun load("):
            engine_source.index("fun attachSurface(")
        ]
        self.assertLess(
            load_body.index("applyRenderingProfile(settings.renderingProfile)"),
            load_body.index("applyDecoderBackend(settings.decoderBackend)"),
        )
        self.assertIn('MPVLib.setPropertyString("glsl-shaders", serialized)', engine_source)
        self.assertIn('MPVLib.getPropertyString("glsl-shaders")', engine_source)
        self.assertIn("Anime4K 属性已核验", engine_source)
        settings_store_source = (REPO_ROOT / 'apps/android/src/main/java/com/kiyori/runtime/player/PlayerSettingsStore.kt').read_text(
            encoding="utf-8"
        )
        self.assertIn("private fun readAnime4KMode(): Anime4KMode", settings_store_source)
        self.assertIn(
            "val migratedId = migrateLegacyAnime4KPersistedId(storedId)",
            settings_store_source,
        )
        self.assertIn(
            "preferences.edit { putString(KEY_ANIME4K_MODE, migratedId) }",
            settings_store_source,
        )
        self.assertIn("anime4KMode = readAnime4KMode()", settings_store_source)
        self.assertIn('FULL_VIDEO("full_video"', models_source)
        self.assertIn('PlayerNetworkCachePolicy.FULL_VIDEO -> "完整缓存"', settings_page_source)
        for source in (
            models_source,
            settings_store_source,
            settings_page_source,
            service_source,
            engine_source,
        ):
            self.assertNotIn("fullVideoCacheEnabled", source)
        self.assertNotIn("TOGGLE_FULL_VIDEO_CACHE", settings_page_source)
        self.assertNotIn("KEY_FULL_VIDEO_CACHE_ENABLED", settings_store_source)
        self.assertNotIn('"stream-start"', engine_source)
        self.assertNotIn('"stream-end"', engine_source)
        self.assertIn('MPVLib.getPropertyNode("demuxer-cache-state")', engine_source)
        self.assertIn('MPVLib.command(\n                "dump-cache"', engine_source)
        self.assertIn("prepareThumbnailSource(request.originalSource, request.responsePositionSeconds)", service_source)
        self.assertIn("activeThumbnailRequest", service_source)
        preview_policy = models_source.split("internal fun canRequestPlayerSeekPreview(", 1)[1].split("@Immutable", 1)[0]
        self.assertNotIn("state.fullVideoCacheComplete", preview_policy)
        self.assertIn("!settingsEnabled", preview_policy)
        self.assertIn("state.durationSeconds <= 0.0", preview_policy)
        self.assertIn("canRequestPlayerSeekPreview(", session_source)
        self.assertNotIn(
            "requestUri.startsWith(\"http://\"",
            session_source,
        )
        self.assertNotIn(
            'runCatching { MPVLib.getPropertyNode("demuxer-cache-state") }',
            engine_source,
        )
        self.assertNotIn('"video-params/codec-profile"', engine_source)
        self.assertIn(
            'MPVLib.getPropertyString("track-list/$index/codec-profile")',
            engine_source,
        )
        self.assertIn('data["reason"]?.asString()', engine_source)
        self.assertIn('data["file_error"]?.asString()', engine_source)
        self.assertNotIn('data["reason"]?.asInt()', engine_source)
        self.assertIn('normalizedName == "range"', protocol_source)
        self.assertIn('normalizedName.startsWith("sec-ch-ua")', protocol_source)
        self.assertIn('normalizedName.startsWith("sec-fetch-")', protocol_source)
        self.assertIn(
            "val created = MpvPlayerEngine(applicationContext, engineListener)",
            service_source,
        )
        self.assertIn("PlayerNetworkSnapshotObserver(", service_source)
        self.assertIn(".also(PlayerNetworkSnapshotObserver::start)", service_source)
        self.assertIn("networkSnapshotObserver?.stop()", service_source)
        self.assertIn(
            "connectivityManager.registerDefaultNetworkCallback(callback, handler)",
            network_source,
        )
        self.assertIn(
            "connectivityManager.unregisterNetworkCallback(callback)",
            network_source,
        )
        self.assertIn(
            "handler.postDelayed(publishRunnable, PLAYER_NETWORK_SNAPSHOT_COALESCE_MILLIS)",
            network_source,
        )
        self.assertNotIn("bindProcessToNetwork", network_source)
        apply_settings_body = service_source[
            service_source.index("override fun applySettings("):
            service_source.index("override fun applyVideoFitMode(")
        ]
        self.assertLess(
            apply_settings_body.index(
                "activeEngine.applyRenderingProfile(settings.renderingProfile)"
            ),
            apply_settings_body.index(
                "activeEngine.applyDecoderBackend(settings.decoderBackend)"
            ),
        )
        self.assertIn("runtimeHandler.post", service_source)
        self.assertNotIn("MpvPlayerEngine", session_source)
        self.assertNotIn("PlayerMediaResolver", session_source)
        self.assertNotIn("MPVLib", session_source)
        self.assertIn("beginPendingPlayerSurfaceAttach", session_source)
        self.assertIn("onSurfaceAttached", session_source)
        self.assertIn("pendingUserSeekLoadCommandId", session_source)
        self.assertIn("isPlayerUserSeekEvent(", session_source)
        self.assertIn('MPVLib.setPropertyString("vo", "null")', engine_source)
        self.assertIn('MPVLib.setPropertyString("vo", videoOutput)', engine_source)
        self.assertIn("requireFullVideoCacheRoot(create = true)", engine_source)
        self.assertIn("requireFullVideoCacheRoot(create = false)", engine_source)
        boost_body = session_source[
            session_source.index("fun beginLongPressSpeedBoost("):
            session_source.index("fun setAudioTrack(")
        ]
        self.assertIn("resolveLongPressPlayerSpeed(snapshot.speed)", boost_body)
        self.assertIn("activeLongPressSpeedBoost", boost_body)
        self.assertNotIn("setLastPlaybackSpeed", boost_body)

        controls_source = (
            REPO_ROOT / 'apps/android/src/main/java/com/kiyori/feature/player/PlayerControls.kt'
        ).read_text(encoding="utf-8")
        # The baseline UI now delegates chrome, panels and diagnostics to their
        # actual owners; a directory migration must not restore obsolete controls.
        chrome_source = (REPO_ROOT / "apps/android/src/main/java/com/kiyori/feature/player/PlayerChrome.kt").read_text(encoding="utf-8")
        for owner in ("PlayerTopControls(", "PlayerBottomControls(", "PlayerAuxiliaryControls("):
            self.assertIn(owner, controls_source)
            self.assertIn(owner, chrome_source)
        self.assertIn("slotWidth: Dp = 48.dp", chrome_source)
        self.assertIn("modifier.width(slotWidth).height(48.dp)", chrome_source)
        self.assertIn("Modifier.size(maxOf(32.dp, iconSize))", chrome_source)
        self.assertIn("enabled = enabled, role = Role.Button", chrome_source)
        self.assertIn("if (enabled) 1f else 0.32f", chrome_source)
        self.assertGreaterEqual(controls_source.count("softWrap = false"), 2)
        self.assertIn("PLAYER_SPEED_MENU_OPTIONS", controls_source)
        self.assertIn('"经典 A+ · 双重强化"', controls_source)
        self.assertIn('"动漫旗舰 Ultra · 8e6 推荐"', controls_source)
        popup_body = controls_source[
            controls_source.index("private fun PlayerPopupMenu("):
            controls_source.index("internal fun LegacySeekBar(")
        ]
        self.assertIn("shape = RoundedCornerShape(20.dp)", popup_body)
        self.assertIn("containerColor = PlayerPopupBackground", popup_body)
        self.assertIn("tonalElevation = 0.dp", popup_body)
        self.assertNotIn(".background(PlayerPopupBackground)", popup_body)
        player_screen_source = (REPO_ROOT / "apps/android/src/main/java/com/kiyori/feature/player/PlayerScreen.kt").read_text(encoding="utf-8")
        self.assertIn("PlayerPanelHost(panel, session, state", player_screen_source)
        diagnostics_source = (REPO_ROOT / "apps/android/src/main/java/com/kiyori/feature/player/PlayerDiagnosticsPanel.kt").read_text(encoding="utf-8")
        self.assertIn("PlayerPanelFrame(", diagnostics_source)
        self.assertIn(".horizontalScroll(rememberScrollState())", diagnostics_source)
        self.assertIn("PlayerDebugLogFilter.entries", diagnostics_source)
        self.assertIn("LazyColumn(", diagnostics_source)
        self.assertIn("buildPlayerDebugLogReport(", diagnostics_source)
        self.assertIn("confirmClear", diagnostics_source)

        gesture_source = (
            REPO_ROOT / 'apps/android/src/main/java/com/kiyori/feature/player/PlayerGestureLayer.kt'
        ).read_text(encoding="utf-8")
        self.assertIn("awaitEachGesture", gesture_source)
        self.assertIn(".pointerInput(state.request?.requestId, gesturesEnabled)", gesture_source)
        self.assertIn("val latestState by rememberUpdatedState(state)", gesture_source)
        self.assertNotIn("pointerInput(enabled, state.positionSeconds)", gesture_source)
        self.assertNotIn(
            "pointerInput(enabled, state.positionSeconds, state.durationSeconds",
            gesture_source,
        )
        self.assertIn("PLAYER_LONG_PRESS_SPEED_THRESHOLD_MILLIS", gesture_source)
        self.assertIn("session.beginLongPressSpeedBoost()", gesture_source)
        self.assertIn("session.endLongPressSpeedBoost()", gesture_source)
        self.assertIn("verticalOnRight = true", gesture_source)
        self.assertIn("verticalOnRight = false", gesture_source)

        log_buffer_source = (
            REPO_ROOT / 'apps/android/src/main/java/com/kiyori/runtime/player/PlayerDebugLogBuffer.kt'
        ).read_text(encoding="utf-8")
        self.assertIn('NETWORK_AND_LOADING("网络与加载")', log_buffer_source)
        self.assertIn('SURFACE_AND_RENDER("画面与 Surface")', log_buffer_source)
        self.assertIn("MutableStateFlow(0L)", log_buffer_source)

        callback_source = (
            REPO_ROOT / 'apps/android/src/compatibility/aidl/com/ai/assistance/operit/core/player/runtime/IPlayerRuntimeCallback.aidl'
        ).read_text(encoding="utf-8")
        self.assertIn("onDiagnosticLog", callback_source)
        self.assertIn("onMediaIdentityChanged", callback_source)


if __name__ == "__main__":
    unittest.main()
