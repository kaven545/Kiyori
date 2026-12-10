package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.ToolGetter
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn

internal fun ToolRegistrationContext.registerBrowserAndWebTools() {
    listOf("browser_development_query", "browser_development_apply").forEach { name ->
        handler.registerTool(
            name = name,
            descriptionGenerator = { tool ->
                val fields = tool.parameters.associate { it.name to it.value }
                "Browser development: ${fields["action"].orEmpty()} ${fields["target"].orEmpty()} ${fields["id"].orEmpty()}"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) },
        )
    }

    // Web搜索工具
    handler.registerSuspendTool(
            name = "visit_web",
            descriptionGenerator = { tool ->
                val url = tool.parameters.find { it.name == "url" }?.value
                val visitKey = tool.parameters.find { it.name == "visit_key" }?.value
                val linkNumber = tool.parameters.find { it.name == "link_number" }?.value

                when {
                    !visitKey.isNullOrBlank() && !linkNumber.isNullOrBlank() ->
                            s(
                                    R.string.toolreg_visit_web_search_link_desc,
                                    linkNumber,
                                    visitKey.take(8)
                            )
                    !url.isNullOrBlank() -> s(R.string.toolreg_visit_web_url_desc, url)
                    else -> s(R.string.toolreg_visit_web_desc)
                }
            },
            executor = { tool ->
                val webVisitTool = ToolGetter.getWebVisitTool(context)
                webVisitTool.invokeSuspend(tool)
            }
    )

    handler.registerTool(
            name = "browser_click",
            descriptionGenerator = { tool ->
                val ref = tool.parameters.find { it.name == "ref" }?.value ?: ""
                val selector = tool.parameters.find { it.name == "selector" }?.value ?: ""
                when {
                    ref.isNotBlank() -> "Click browser element ref $ref from browser_snapshot"
                    selector.isNotBlank() -> "Click browser element by selector $selector"
                    else -> "Click browser element (missing ref/selector)"
                }
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_close",
            descriptionGenerator = { "Close the current browser tab" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_close_all",
            descriptionGenerator = { "Close all browser tabs" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_console_messages",
            descriptionGenerator = { "Read browser console messages" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_drag",
            descriptionGenerator = { "Drag between browser element refs" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_evaluate",
            descriptionGenerator = { "Evaluate JavaScript against the current browser page" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_file_upload",
            descriptionGenerator = { "Resolve the active browser file chooser" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_fill_form",
            descriptionGenerator = { "Fill multiple browser form fields" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_handle_dialog",
            descriptionGenerator = { "Handle the current browser dialog" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_hover",
            descriptionGenerator = { "Hover a browser element by ref" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_navigate",
            descriptionGenerator = { tool ->
                val url = tool.parameters.find { it.name == "url" }?.value ?: ""
                "Navigate browser to ${url.ifBlank { "(missing url)" }}"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_navigate_back",
            descriptionGenerator = { "Navigate browser back" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_network_requests",
            descriptionGenerator = { "Read browser network requests" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_page_source",
            descriptionGenerator = { tool ->
                val scope = tool.parameters.find { it.name == "scope" }?.value ?: ""
                "Read browser page source from ${scope.ifBlank { "(missing scope)" }}"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_press_key",
            descriptionGenerator = { tool ->
                val key = tool.parameters.find { it.name == "key" }?.value ?: ""
                "Press browser key ${key.ifBlank { "(missing key)" }}"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_resize",
            descriptionGenerator = { "Resize browser viewport" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_run_code",
            descriptionGenerator = {
                "Run the documented Android WebView Playwright Page and locator subset; unsupported page methods return a structured Unsupported Playwright API error"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_select_option",
            descriptionGenerator = { "Select options in a browser control" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_snapshot",
            descriptionGenerator = { "Capture a browser accessibility snapshot, including same-origin iframe content" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerSuspendTool(
            name = "browser_take_screenshot",
            descriptionGenerator = { "Capture the visible browser window pixels" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).browserTakeScreenshotSuspend(tool) }
    )

    handler.registerTool(
            name = "browser_tabs",
            descriptionGenerator = { tool ->
                val action = tool.parameters.find { it.name == "action" }?.value ?: ""
                "Manage shared normal/incognito browser tabs with action ${action.ifBlank { "(missing action)" }}"
            },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_type",
            descriptionGenerator = { "Type into a browser element by ref" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    handler.registerTool(
            name = "browser_wait_for",
            descriptionGenerator = { "Wait for browser text or time conditions" },
            executor = { tool -> ToolGetter.getBrowserSessionTools(context).invoke(tool) }
    )

    // HTTP请求工具
    val httpTools = ToolGetter.getHttpTools(context)

    // 发送HTTP请求
    handler.registerTool(
            name = "http_request",
            descriptionGenerator = { tool ->
                val url = tool.parameters.find { it.name == "url" }?.value ?: ""
                val method = tool.parameters.find { it.name == "method" }?.value ?: "GET"
                s(R.string.toolreg_http_request_desc, method, url)
            },
            executor =
                    object : ToolExecutor by SuspendToolExecutor(action = { tool -> httpTools.httpRequest(tool) }) {

                        override fun invokeAndStream(
                                tool: AITool
                        ): kotlinx.coroutines.flow.Flow<ToolResult> {
                            return flow { emitAll(httpTools.httpRequestStream(tool)) }.flowOn(Dispatchers.IO)
                        }
                    }
    )

    // 多部分表单请求（文件上传）
    handler.registerSuspendTool(
            name = "multipart_request",
            descriptionGenerator = { tool ->
                val url = tool.parameters.find { it.name == "url" }?.value ?: ""
                val filesParam = tool.parameters.find { it.name == "files" }?.value ?: "[]"
                val filesCount =
                        try {
                            JSONArray(filesParam).length()
                        } catch (e: Exception) {
                            0
                        }
                s(R.string.toolreg_multipart_request_desc, url, filesCount)
            },
            executor = { tool ->
                httpTools.multipartRequest(tool)
            }
    )

    // 管理Cookie工具
    handler.registerSuspendTool(
            name = "manage_cookies",
            descriptionGenerator = { tool ->
                val action =
                        tool.parameters.find { it.name == "action" }?.value?.lowercase() ?: "get"
                val domain = tool.parameters.find { it.name == "domain" }?.value ?: ""
                when (action) {
                    "get" ->
                            if (domain.isBlank()) {
                                s(R.string.toolreg_manage_cookies_get_all_desc)
                            } else {
                                s(R.string.toolreg_manage_cookies_get_domain_desc, domain)
                            }
                    "set" -> s(R.string.toolreg_manage_cookies_set_domain_desc, domain)
                    "clear" ->
                            if (domain.isBlank()) {
                                s(R.string.toolreg_manage_cookies_clear_all_desc)
                            } else {
                                s(R.string.toolreg_manage_cookies_clear_domain_desc, domain)
                            }
                    else -> s(R.string.toolreg_manage_cookies_desc, action)
                }
            },
            executor = { tool -> httpTools.manageCookies(tool) }
    )

}
