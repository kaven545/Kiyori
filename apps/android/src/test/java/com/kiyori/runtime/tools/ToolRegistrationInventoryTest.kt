package com.kiyori.runtime.tools

import com.kiyori.runtime.tools.builtin.standard.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.spy

class ToolRegistrationInventoryTest {
    @Test
    fun `coordinator registers the entire baseline inventory exactly once across all domains`() {
        ToolRegistrationTestFixture().use { fixture ->
            // Isolate Android-backed constructors, while executing the real coordinator and registry.
            val owners = listOf(
                Mockito.mockConstruction(StandardMusicLibraryTools::class.java),
                Mockito.mockConstruction(StandardMediaStudioTools::class.java),
                Mockito.mockConstruction(StandardQuestionBankTools::class.java),
                Mockito.mockConstruction(StandardWebPackagerTools::class.java),
                Mockito.mockConstruction(StandardMusicPlaybackTools::class.java),
                Mockito.mockConstruction(StandardWorkflowTools::class.java),
                Mockito.mockConstruction(StandardChatManagerTool::class.java),
                Mockito.mockConstruction(StandardHttpTools::class.java),
                Mockito.mockConstruction(StandardFFmpegToolExecutor::class.java),
                Mockito.mockConstruction(StandardFFmpegInfoToolExecutor::class.java),
                Mockito.mockConstruction(StandardFFmpegProbeToolExecutor::class.java),
                Mockito.mockConstruction(StandardFFmpegConvertToolExecutor::class.java),
            )
            try {
                val handler = spy(fixture.handler)
                registerAllTools(handler, fixture.context)
                val expected = baselineInventory.lines().filter { it.isNotBlank() }.sorted()
                assertEquals(expected, handler.getAllToolNames())
                val registrations = Mockito.mockingDetails(handler).invocations.filter {
                    it.method.name == "registerTool" && it.method.parameterTypes.lastOrNull() == ToolExecutor::class.java
                }.map { it.arguments.first() as String }
                assertEquals(expected.size, registrations.size)
                assertEquals(expected.associateWith { 1 }, registrations.groupingBy { it }.eachCount())
                for (name in listOf("list_files", "grep_code", "browser_snapshot", "http_request", "music_library",
                    "question_bank", "web_packager", "create_workflow", "get_character_card", "tap", "bluetooth_connect", "proxy", "package_proxy")) {
                    assertNotNull(name, handler.getToolExecutor(name))
                }
                for (name in listOf("grep_code", "grep_context", "sleep", "music_play", "create_workflow")) {
                    assertTrue(name, handler.getToolExecutor(name) is SuspendToolExecutor)
                }
                // Registering twice must still leave one executor per stable name.
                handler.registerDefaultTools()
                val afterDefaultRegistration = Mockito.mockingDetails(handler).invocations.size
                handler.registerDefaultTools()
                assertEquals(afterDefaultRegistration + 1, Mockito.mockingDetails(handler).invocations.size)
                assertEquals(expected, handler.getAllToolNames())
            } finally {
                owners.asReversed().forEach { it.close() }
            }
        }
    }

    // Frozen from HEAD b736b75748af80182c581d574e339dccfdc6086a, including constant and loop names.
    private val baselineInventory = """
        query_memory
        get_memory_by_title
        create_memory
        update_memory
        delete_memory
        append_diary
        memory_folders
        move_memory
        link_memories
        query_memory_links
        update_memory_link
        delete_memory_link
        agent_status
        apply_file
        bluetooth_accept
        bluetooth_ble_connect
        bluetooth_ble_discover_services
        bluetooth_ble_read_characteristic
        bluetooth_ble_read_notifications
        bluetooth_ble_subscribe_characteristic
        bluetooth_ble_write_and_read_characteristic
        bluetooth_ble_write_characteristic
        bluetooth_close
        bluetooth_connect
        bluetooth_listen
        bluetooth_read
        bluetooth_send
        bluetooth_send_and_read
        browser_click
        browser_close
        browser_close_all
        browser_console_messages
        browser_development_apply
        browser_development_query
        browser_drag
        browser_evaluate
        browser_file_upload
        browser_fill_form
        browser_handle_dialog
        browser_hover
        browser_navigate
        browser_navigate_back
        browser_network_requests
        browser_page_source
        browser_press_key
        browser_resize
        browser_run_code
        browser_select_option
        browser_snapshot
        browser_tabs
        browser_take_screenshot
        browser_type
        browser_wait_for
        calculate
        call_chat_model
        capture_screenshot
        catalog_read_tool_sources
        clear_active_character_card
        click_element
        manage_conversation_plan
        spawn_subagent
        fork_subagent
        message_subagent
        check_subagent
        interrupt_subagent
        list_subagent_models
        close_all_virtual_displays
        close_terminal_session
        control_brightness
        control_flashlight
        control_volume
        convert_timezone
        copy_file
        create_character_card
        create_file
        create_model_config
        create_new_chat
        create_terminal_session
        create_workflow
        delete_character_card
        delete_chat
        delete_file
        delete_model_config
        delete_workflow
        device_info
        disable_workflow
        download_file
        edit_file
        enable_workflow
        environment_check
        environment_list
        environment_open
        environment_plan
        environment_status
        execute_hidden_terminal_command
        execute_in_terminal_session
        execute_in_terminal_session_streaming
        execute_intent
        execute_sandbox_script_direct
        execute_shell
        export_character_card_to_tavern_json
        ffmpeg_convert
        ffmpeg_execute
        ffmpeg_info
        ffmpeg_probe
        file_exists
        file_info
        find_chat
        find_files
        get_all_workflows
        get_app_usage_time
        get_artifact_paths
        get_bluetooth_state
        get_character_card
        get_chat_messages
        get_chat_messages_range
        get_device_location
        get_function_model_config
        get_notifications
        get_page_info
        get_speech_services_config
        get_system_setting
        get_terminal_session_screen
        get_workflow
        grep_code
        grep_context
        http_request
        import_character_card_from_tavern_json
        input_in_terminal_session
        install_app
        list_bluetooth_bonded_devices
        list_character_cards
        list_character_cards_settings
        list_chats
        list_files
        list_function_model_configs
        list_installed_apps
        list_model_configs
        list_recent_apps
        list_sandbox_packages
        long_press
        make_directory
        manage_cookies
        media_register_from_path
        media_studio
        models_list_summaries
        modify_system_setting
        move_file
        multipart_request
        music_library
        music_pause
        music_play
        music_play_queue
        music_resume
        music_seek
        music_set_volume
        music_status
        music_stop
        open_file
        package_proxy
        patch_workflow
        press_key
        proxy
        question_bank
        read_environment_variable
        read_file
        read_file_binary
        read_file_full
        read_file_part
        request_bluetooth_permission
        request_enable_bluetooth
        restart_mcp_with_logs
        run_ui_subagent
        scan_bluetooth_devices
        screen_control_act
        screen_control_observe
        screen_control_run
        screen_control_window
        search
        send_broadcast
        send_message_to_ai
        send_message_to_ai_streaming
        send_notification
        set_active_character_card
        set_function_model_config
        set_input_text
        set_sandbox_package_enabled
        set_speech_services_config
        share_file
        sleep
        software_settings_exec
        start_app
        start_chat_service
        stop_app
        stop_chat_service
        swipe
        switch_chat
        tap
        test_model_config_connection
        test_tts_playback
        theme_apply_config
        theme_list_configs
        toast
        tool_permissions_check
        tool_permissions_list
        trigger_tasker_event
        trigger_workflow
        tts_get_current_config_id
        tts_list_configs
        tts_set_current_config_id
        uninstall_app
        unzip_files
        update_character_card
        update_chat_title
        update_model_config
        update_user_preferences
        update_user_profile
        update_workflow
        use_package
        visit_web
        weather_service
        web_packager
        write_environment_variable
        write_file
        write_file_binary
        zip_files
    """.trimIndent()
}
