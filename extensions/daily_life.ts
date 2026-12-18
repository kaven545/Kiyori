/*
METADATA
{
    "name": "daily_life",
    "version": "1.0.0",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "设备与日常助手",
        "en": "Device & Daily Assistant"
    },
    "description": {
        "zh": "控制本机常用硬件与日常事务：手电筒开关/亮度、多通道音量调节、屏幕亮度、闹钟、日历提醒、一次性定时唤醒 AI、短信/拨号/微信 QQ 分享、截图拍照、深色模式、Wi-Fi、设备状态与快捷天气查询。注意：综合天气预报/空气质量/预警优先用 qweather，跨时区换算优先用 time，蓝牙/应用管理/底层系统设置优先用 system_tools。",
        "en": "Control common device hardware and daily tasks: flashlight on/off & strength, multi-stream volume, screen brightness, alarms, calendar reminders, one-time scheduled AI wakeups, SMS/calls/WeChat/QQ sharing, screenshots/camera, dark mode, Wi-Fi, device status, and quick weather lookup. Use qweather for detailed forecasts/AQI/alerts, time for timezone math, and system_tools for Bluetooth/apps/low-level settings."
    },
    "enabledByDefault": true,
    "category": "Life",
    "tools": [
        {
            "name": "get_current_date",
            "description": {
                "zh": "获取当前本地日期、星期与时间（支持 short、medium、long 三种展示格式）。",
                "en": "Get the current local date, weekday, and time in short, medium, or long format."
            },
            "parameters": [
                {
                    "name": "format",
                    "description": { "zh": "日期格式：short | medium（默认）| long。", "en": "Date format: short | medium (default) | long." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "device_status",
            "description": {
                "zh": "获取设备实时健康状态：电量与充电状态、内存与存储占用、机型系统版本及当前网络类型。",
                "en": "Read live device status: battery level/charging, RAM and storage usage, model/Android version, and network type."
            },
            "parameters": []
        },
        {
            "name": "toggle_flashlight",
            "description": {
                "zh": "通过 Android 标准 CameraManager 打开、关闭或切换手电筒（无需特殊权限；Android 13+ 支持亮度档位调节）。",
                "en": "Turn on, turn off, or toggle the device flashlight via standard Android CameraManager (no special permissions; Android 13+ supports torch strength)."
            },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "目标状态：on（打开）| off（关闭）| toggle（切换）| status（仅查询状态）。", "en": "Target state: on | off | toggle | status." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "strength",
                    "description": { "zh": "可选手电筒亮度档位整数（仅 Android 13+ 且硬件支持多级调光时生效，1..max_strength）。", "en": "Optional torch strength level integer (Android 13+ with multi-level hardware only, 1..max_strength)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "strength_percent",
                    "description": { "zh": "可选手电筒亮度百分比（1–100，仅 Android 13+ 支持多级调光时生效）。", "en": "Optional torch brightness percentage (1-100, Android 13+ multi-level hardware only)." },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "get_flashlight_state",
            "description": {
                "zh": "查询设备手电筒硬件支持情况、当前开关状态及是否支持多级亮度调节。",
                "en": "Query flashlight availability, current on/off state, and multi-level brightness support."
            },
            "parameters": []
        },
        {
            "name": "adjust_volume",
            "description": {
                "zh": "通过 Android 标准 AudioManager 调节设备音量（无需无障碍或 Root），支持增减、设定精确百分比/档位及静音切换。",
                "en": "Adjust device audio volume via standard Android AudioManager (no Accessibility or Root needed): step up/down, set exact percent/level, or mute/unmute."
            },
            "parameters": [
                {
                    "name": "action",
                    "description": { "zh": "动作：up（调高）| down（调低）| set（精确设置）| mute（静音）| unmute（取消静音）| toggle_mute（切换静音）| get（仅查询）。", "en": "Action: up | down | set | mute | unmute | toggle_mute | get." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "stream",
                    "description": { "zh": "音频通道：media（默认，媒体）| ring（铃声）| alarm（闹钟）| notification（通知）| call（通话）| system（系统）。", "en": "Audio stream: media (default) | ring | alarm | notification | call | system." },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "count",
                    "description": { "zh": "仅 up/down 使用：步进次数（1–20，默认 1）。", "en": "For up/down only: step count (1-20, default: 1)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "percent",
                    "description": { "zh": "仅 set 使用：目标音量百分比（0–100）。", "en": "For set only: target volume percentage (0-100)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "level",
                    "description": { "zh": "仅 set 使用：目标离散音量档位整数。", "en": "For set only: exact discrete volume level integer." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "show_ui",
                    "description": { "zh": "是否在屏幕弹出系统音量条（默认 false）。", "en": "Whether to show the system volume overlay (default: false)." },
                    "type": "boolean",
                    "required": false
                }
            ]
        },
        {
            "name": "get_volume",
            "description": {
                "zh": "查询指定音频通道的当前音量、最大档位、百分比、静音状态与响铃模式。",
                "en": "Read current volume level, max level, percentage, mute state, and ringer mode for an audio stream."
            },
            "parameters": [
                {
                    "name": "stream",
                    "description": { "zh": "音频通道：media（默认）| ring | alarm | notification | call | system。", "en": "Audio stream: media (default) | ring | alarm | notification | call | system." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "set_brightness",
            "description": {
                "zh": "查询或调节屏幕亮度与自动亮度模式（修改亮度需授予 Kiyori「修改系统设置」WRITE_SETTINGS 权限）。",
                "en": "Read or adjust screen brightness and auto-brightness mode (writing requires Android WRITE_SETTINGS permission)."
            },
            "parameters": [
                {
                    "name": "action",
                    "description": { "zh": "动作：get（查询当前亮度）| set（设置亮度）| auto（开启自动亮度）| manual（切回手动亮度）。", "en": "Action: get | set | auto | manual." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "percent",
                    "description": { "zh": "仅 set 使用：目标亮度百分比（0–100）。", "en": "For set only: target brightness percentage (0-100)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "level",
                    "description": { "zh": "仅 set 使用：目标亮度值（0–255）。", "en": "For set only: target brightness value (0-255)." },
                    "type": "number",
                    "required": false
                }
            ]
        },
        {
            "name": "set_reminder",
            "description": {
                "zh": "打开系统日历并预填提醒事项，需用户在日历界面点击确认保存。",
                "en": "Open the system calendar event editor prefilled with reminder details; the user must confirm saving."
            },
            "parameters": [
                {
                    "name": "title",
                    "description": { "zh": "提醒或日程标题。", "en": "Reminder or calendar event title." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "description",
                    "description": { "zh": "提醒补充说明（可选）。", "en": "Additional reminder notes (optional)." },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "due_date",
                    "description": { "zh": "开始时间（ISO 8601 字符串，例如 2026-12-20T09:00:00+08:00；留空默认当前时间）。", "en": "Start time as an ISO 8601 string (e.g. 2026-12-20T09:00:00+08:00; defaults to now)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "schedule_one_time_task",
            "description": {
                "zh": "创建一次性定时工作流，在指定时间自动唤醒当前对话的 AI 执行任务并在完成后自动删除自身。",
                "en": "Schedule a one-time workflow that wakes the AI in the current chat at a specific time and deletes itself after execution."
            },
            "parameters": [
                {
                    "name": "trigger_time",
                    "description": { "zh": "触发时间（格式示例：2026-12-20 10:30 或 2026-12-20T10:30:00）。", "en": "Trigger time (examples: 2026-12-20 10:30 or 2026-12-20T10:30:00)." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "到达时间后发给 AI 的唤醒指令内容（可选）。", "en": "Prompt/message delivered to the AI when triggered (optional)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "set_alarm",
            "description": {
                "zh": "打开系统闹钟并预填时间、标签与重复星期，需用户在时钟界面核对确认。",
                "en": "Open the system clock prefilled with alarm time, label, and optional repeat days; user confirms saving."
            },
            "parameters": [
                {
                    "name": "hour",
                    "description": { "zh": "闹钟小时（0–23 整数）。", "en": "Alarm hour (integer 0-23)." },
                    "type": "number",
                    "required": true
                },
                {
                    "name": "minute",
                    "description": { "zh": "闹钟分钟（0–59 整数）。", "en": "Alarm minute (integer 0-59)." },
                    "type": "number",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "闹钟标签备注。", "en": "Alarm label." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "days",
                    "description": { "zh": "可选重复星期数组（1=周日，2=周一 … 7=周六）。", "en": "Optional repeat weekday array (1=Sunday, 2=Monday ... 7=Saturday)." },
                    "type": "array",
                    "required": false
                }
            ]
        },
        {
            "name": "send_message",
            "description": {
                "zh": "打开系统短信编辑页并预填收件人与正文，由用户确认发送。",
                "en": "Open the SMS composer prefilled with recipient and message body for user confirmation."
            },
            "parameters": [
                {
                    "name": "phone_number",
                    "description": { "zh": "收件人电话号码。", "en": "Recipient phone number." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "message",
                    "description": { "zh": "短信正文内容。", "en": "SMS body text." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "wechat_send_message",
            "description": {
                "zh": "调起微信文本分享界面并预填消息，由用户选择联系人并确认发送。",
                "en": "Open WeChat text share UI with prefilled content; the user picks a contact and confirms sending."
            },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "要分享发送的文本内容。", "en": "Text content to share." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "qq_send_message",
            "description": {
                "zh": "调起 QQ 文本分享界面并预填消息，由用户选择联系人并确认发送。",
                "en": "Open QQ text share UI with prefilled content; the user picks a contact and confirms sending."
            },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "要分享发送的文本内容。", "en": "Text content to share." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "wechat_post_moments",
            "description": {
                "zh": "尝试调起微信朋友圈或微信分享界面并预填文案，由用户确认发布。",
                "en": "Attempt to open WeChat Moments or share UI with prefilled text for user confirmation."
            },
            "parameters": [
                {
                    "name": "message",
                    "description": { "zh": "要发布的文案内容。", "en": "Text content to post." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "make_phone_call",
            "description": {
                "zh": "打开系统拨号盘并填入号码（普通呼叫需用户点击拨出）。",
                "en": "Open the dialer prefilled with the phone number (standard calls require user tap to dial)."
            },
            "parameters": [
                {
                    "name": "phone_number",
                    "description": { "zh": "电话号码。", "en": "Phone number to dial." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "emergency",
                    "description": { "zh": "是否为紧急呼叫（默认 false）。", "en": "Whether this is an emergency call (default: false)." },
                    "type": "boolean",
                    "required": false
                }
            ]
        },
        {
            "name": "search_weather",
            "description": {
                "zh": "快捷查询指定城市或当前位置的实时与近期天气（复用 Kiyori 统一天气引擎；深度预报/AQI/预警请优先使用 qweather）。",
                "en": "Quick weather lookup for a city or current location via Kiyori's unified weather engine (use qweather for full forecasts/AQI/alerts)."
            },
            "parameters": [
                {
                    "name": "location",
                    "description": { "zh": "城市名称，留空或传 current 表示当前位置。", "en": "City name, or omit / pass 'current' for current location." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "toggle_wifi",
            "description": {
                "zh": "开启或关闭 Wi-Fi：已授权 Shizuku/Root 时直接切换并校验结果；普通权限下自动打开系统网络设置面板由用户确认。",
                "en": "Toggle Wi-Fi: executes directly when Shizuku/Root is available with strict exit-code verification, or opens Android's Internet Connectivity panel for user confirmation."
            },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "目标状态：on（开启）| off（关闭）。", "en": "Target state: on | off." },
                    "type": "string",
                    "required": true
                }
            ]
        },
        {
            "name": "take_screenshot",
            "description": {
                "zh": "截取当前设备屏幕并保存为图片文件（可指定保存路径）。",
                "en": "Capture the current device screen to an image file (optional destination file path)."
            },
            "parameters": [
                {
                    "name": "file_path",
                    "description": { "zh": "可选目标保存路径，例如 /sdcard/Pictures/screenshot.png；留空使用默认路径。", "en": "Optional destination path such as /sdcard/Pictures/screenshot.png." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "take_photo",
            "description": {
                "zh": "打开系统相机应用进行拍照，由用户完成拍摄。",
                "en": "Open the camera app so the user can capture a photo."
            },
            "parameters": []
        },
        {
            "name": "toggle_dark_mode",
            "description": {
                "zh": "切换深色模式：支持 scope=app（直接切换 Kiyori 应用主题，零特权生效）或 scope=system（通过 Shizuku/Root 切换系统暗色模式，无特权时打开系统显示设置页）。",
                "en": "Switch dark mode: scope='app' changes Kiyori's own theme with zero privileges; scope='system' (default) uses Shizuku/Root with exit-code check or opens Android Display Settings."
            },
            "parameters": [
                {
                    "name": "state",
                    "description": { "zh": "模式：on（深色）| off（浅色）| auto（跟随系统/自动）。", "en": "Mode: on | off | auto." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "scope",
                    "description": { "zh": "作用范围：system（默认，系统深色模式）| app（Kiyori 应用主题）。", "en": "Target scope: system (default) | app (Kiyori app theme)." },
                    "type": "string",
                    "required": false
                }
            ]
        }
    ]
}*/

const dailyLife = (function () {
    const WEEKDAYS_ZH = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'];
    const WEEKDAYS_EN = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
    const MONTHS_SHORT_EN = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
    const MONTHS_LONG_EN = [
        'January', 'February', 'March', 'April', 'May', 'June',
        'July', 'August', 'September', 'October', 'November', 'December'
    ];

    function pad2(n: number): string {
        return n.toString().padStart(2, '0');
    }

    function isChineseLocale(): boolean {
        const lang = typeof getLang === 'function' ? String(getLang() || '') : '';
        return lang.toLowerCase().startsWith('zh');
    }

    function parseJsonResult(raw: any): any {
        if (typeof raw === 'string') {
            const trimmed = raw.trim();
            if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
                try {
                    return JSON.parse(trimmed);
                } catch (_ignored) {
                    return { raw };
                }
            }
            return { raw };
        }
        return raw;
    }

    function shellSucceeded(result: any): boolean {
        if (!result || typeof result !== 'object') return false;
        if (typeof result.exitCode === 'number') return result.exitCode === 0;
        if (typeof result.exit_code === 'number') return result.exit_code === 0;
        if (typeof result.success === 'boolean') return result.success;
        return false;
    }

    function formatLocalTimezoneId(date: Date): string {
        const offsetMinutes = -date.getTimezoneOffset();
        const sign = offsetMinutes >= 0 ? '+' : '-';
        const abs = Math.abs(offsetMinutes);
        const hh = pad2(Math.floor(abs / 60));
        const mm = pad2(abs % 60);
        return `GMT${sign}${hh}:${mm}`;
    }

    function formatWeekday(date: Date): string {
        const weekdays = isChineseLocale() ? WEEKDAYS_ZH : WEEKDAYS_EN;
        return weekdays[date.getDay()] ?? WEEKDAYS_EN[date.getDay()];
    }

    function formatDateValue(date: Date, format: string): string {
        const year = date.getFullYear();
        const monthIndex = date.getMonth();
        const month = monthIndex + 1;
        const day = date.getDate();
        const hours = pad2(date.getHours());
        const minutes = pad2(date.getMinutes());
        const seconds = pad2(date.getSeconds());
        const zh = isChineseLocale();

        switch (format) {
            case 'short':
                return `${year}-${pad2(month)}-${pad2(day)}`;
            case 'long':
                return zh
                    ? `${year}年${month}月${day}日 ${WEEKDAYS_ZH[date.getDay()]} ${hours}:${minutes}:${seconds}`
                    : `${WEEKDAYS_EN[date.getDay()]}, ${MONTHS_LONG_EN[monthIndex]} ${day}, ${year}, ${hours}:${minutes}:${seconds}`;
            case 'medium':
            default:
                return zh
                    ? `${year}年${month}月${day}日 ${hours}:${minutes}`
                    : `${MONTHS_SHORT_EN[monthIndex]} ${day}, ${year}, ${hours}:${minutes}`;
        }
    }

    async function get_current_date(params?: { format?: string }): Promise<any> {
        const rawFormat = (params?.format || 'medium').trim().toLowerCase();
        if (rawFormat !== 'short' && rawFormat !== 'medium' && rawFormat !== 'long') {
            return {
                success: false,
                message: `不支持的 format 参数: ${params?.format}。请使用 short、medium 或 long。`
            };
        }
        const now = new Date();
        return {
            timestamp: now.getTime(),
            iso: now.toISOString(),
            timezone: formatLocalTimezoneId(now),
            format: rawFormat,
            formatted: formatDateValue(now, rawFormat),
            date: {
                year: now.getFullYear(),
                month: now.getMonth() + 1,
                day: now.getDate(),
                weekday: formatWeekday(now),
                weekdayIndex: now.getDay()
            },
            time: {
                hours: now.getHours(),
                minutes: now.getMinutes(),
                seconds: now.getSeconds()
            }
        };
    }

    async function device_status(): Promise<any> {
        const deviceInfo = await Tools.System.getDeviceInfo();
        return {
            card_type: "device_status",
            battery: {
                level: deviceInfo.batteryLevel,
                charging: deviceInfo.batteryCharging
            },
            memory: {
                total: deviceInfo.totalMemory,
                available: deviceInfo.availableMemory
            },
            storage: {
                total: deviceInfo.totalStorage,
                available: deviceInfo.availableStorage
            },
            device: {
                model: deviceInfo.model,
                manufacturer: deviceInfo.manufacturer,
                androidVersion: deviceInfo.androidVersion
            },
            network: deviceInfo.networkType
        };
    }

    async function toggle_flashlight(params: {
        state: string;
        strength?: number;
        strength_percent?: number;
    }): Promise<any> {
        if (!params || !params.state || typeof params.state !== 'string') {
            return {
                success: false,
                outcome: "failed",
                message: "缺少必填参数 state，请传入 'on'、'off'、'toggle' 或 'status'"
            };
        }
        const state = params.state.trim().toLowerCase();
        if (!['on', 'off', 'toggle', 'status'].includes(state)) {
            return {
                success: false,
                outcome: "failed",
                message: `无效的手电筒状态 '${params.state}'，请使用 'on'、'off'、'toggle' 或 'status'`
            };
        }

        const hasStrength = params.strength !== undefined && params.strength !== null && `${params.strength}`.trim() !== '';
        const hasStrengthPct = params.strength_percent !== undefined && params.strength_percent !== null && `${params.strength_percent}`.trim() !== '';
        if (hasStrength && hasStrengthPct) {
            return {
                success: false,
                outcome: "failed",
                message: "strength 与 strength_percent 不能同时传入，请只提供其中一个"
            };
        }
        if ((state === 'off' || state === 'status') && (hasStrength || hasStrengthPct)) {
            return {
                success: false,
                outcome: "failed",
                message: "仅在开启手电筒时支持指定亮度档位或百分比"
            };
        }

        const options: {
            action: 'on' | 'off' | 'toggle' | 'status';
            strength?: number;
            strength_percent?: number;
        } = {
            action: state as 'on' | 'off' | 'toggle' | 'status'
        };
        if (hasStrength) {
            const parsedStrength = Number(params.strength);
            if (!Number.isInteger(parsedStrength) || parsedStrength < 1) {
                return { success: false, outcome: "failed", message: "strength 必须为正整数" };
            }
            options.strength = parsedStrength;
        }
        if (hasStrengthPct) {
            const parsedPct = Number(params.strength_percent);
            if (!Number.isFinite(parsedPct) || parsedPct < 1 || parsedPct > 100) {
                return { success: false, outcome: "failed", message: "strength_percent 必须为 1–100 之间的数字" };
            }
            options.strength_percent = parsedPct;
        }

        const raw = await Tools.System.controlFlashlight(options);
        const parsed = parseJsonResult(raw);

        // 严格消费宿主观测结果：绝不从请求参数或空对象捏造开关状态。
        const parsedStateRaw = typeof parsed?.state === 'string' ? parsed.state.trim().toLowerCase() : '';
        const hasValidState = ['on', 'off', 'unknown', 'unavailable'].includes(parsedStateRaw);
        const observedEnabled: boolean | null =
            typeof parsed?.enabled === 'boolean'
                ? parsed.enabled
                : parsedStateRaw === 'on'
                    ? true
                    : parsedStateRaw === 'off'
                        ? false
                        : null;

        if (!parsed || (!hasValidState && typeof parsed.enabled !== 'boolean')) {
            return {
                success: false,
                outcome: "unknown",
                card_type: "flashlight",
                requested_state: state === 'status' ? null : state,
                state: "unknown",
                enabled: null,
                confirmed: false,
                reason_code: "HOST_RESPONSE_UNCONFIRMED",
                message: state === 'status'
                    ? "手电筒状态查询未返回可信的硬件观测数据"
                    : "已请求手电筒操作，但未收到可信的硬件观测结果，状态待核实"
            };
        }

        const finalState =
            hasValidState
                ? parsedStateRaw
                : observedEnabled === true
                    ? 'on'
                    : observedEnabled === false
                        ? 'off'
                        : 'unknown';
        const confirmed =
            typeof parsed.confirmed === 'boolean'
                ? parsed.confirmed
                : (finalState === 'on' || finalState === 'off');
        const requestedState =
            typeof parsed.requested_state === 'string'
                ? parsed.requested_state
                : (state === 'on' || state === 'off' ? state : null);
        const supportsStrength = parsed.supports_strength === true;
        const maxStrength = typeof parsed.max_strength === 'number' && parsed.max_strength >= 1 ? parsed.max_strength : 1;
        const strength =
            finalState === 'on' && typeof parsed.strength === 'number' && parsed.strength > 0
                ? parsed.strength
                : null;
        const strengthSuffix =
            strength !== null && maxStrength > 1
                ? `（亮度 ${strength}/${maxStrength}）`
                : '';

        let outcome: string;
        let msg: string;
        if (finalState === 'unavailable') {
            outcome = 'blocked';
            msg = "手电筒当前暂不可用（可能被相机或其他应用占用）";
        } else if (state === 'status') {
            outcome = 'completed';
            msg =
                finalState === 'on'
                    ? `手电筒当前状态：已开启${strengthSuffix}`
                    : finalState === 'off'
                        ? "手电筒当前状态：已关闭"
                        : "手电筒当前状态：未知（尚未收到设备硬件状态回调）";
        } else if (confirmed && (finalState === 'on' || finalState === 'off')) {
            outcome = 'completed';
            msg = finalState === 'on' ? `手电筒已打开${strengthSuffix}` : "手电筒已关闭";
        } else {
            outcome = 'unknown';
            msg = requestedState === 'off'
                ? "已请求关闭手电筒，硬件状态待核实"
                : "已请求开启手电筒，硬件状态待核实";
        }

        return {
            success: finalState !== 'unavailable',
            outcome,
            confirmed,
            card_type: "flashlight",
            message: msg,
            requested_state: requestedState,
            state: finalState,
            enabled: observedEnabled,
            available: parsed.available !== false && finalState !== 'unavailable',
            camera_id: parsed.camera_id ?? null,
            supports_strength: supportsStrength,
            strength,
            max_strength: maxStrength,
            observed_at_ms: typeof parsed.observed_at_ms === 'number' ? parsed.observed_at_ms : null
        };
    }

    async function get_flashlight_state(): Promise<any> {
        return toggle_flashlight({ state: 'status' });
    }

    async function adjust_volume(params: {
        action: string;
        stream?: string;
        count?: number;
        percent?: number;
        level?: number;
        show_ui?: boolean;
    }): Promise<any> {
        if (!params || !params.action || typeof params.action !== 'string') {
            return {
                success: false,
                outcome: "failed",
                message: "缺少必填参数 action（支持 up / down / set / mute / unmute / toggle_mute / get）"
            };
        }
        const action = params.action.trim().toLowerCase();
        const allowedActions = ['up', 'down', 'set', 'mute', 'unmute', 'toggle_mute', 'get'];
        if (!allowedActions.includes(action)) {
            return {
                success: false,
                outcome: "failed",
                message: `无效的 action '${params.action}'，请使用 ${allowedActions.join(' / ')}`
            };
        }
        const stream = (params.stream || 'media').trim().toLowerCase();
        const options: {
            action: 'get' | 'up' | 'down' | 'set' | 'mute' | 'unmute' | 'toggle_mute';
            stream: 'media' | 'music' | 'ring' | 'alarm' | 'notification' | 'call' | 'system';
            count?: number;
            percent?: number;
            level?: number;
            show_ui?: boolean;
        } = {
            action: action as any,
            stream: stream as any,
            show_ui: params.show_ui === true
        };
        if (action === 'up' || action === 'down') {
            const count = params.count === undefined ? 1 : Number(params.count);
            if (!Number.isInteger(count) || count < 1 || count > 20) {
                return { success: false, outcome: "failed", message: "count 必须为 1–20 之间的整数" };
            }
            options.count = count;
        }
        if (action === 'set') {
            const hasPercent = params.percent !== undefined && params.percent !== null && `${params.percent}`.trim() !== '';
            const hasLevel = params.level !== undefined && params.level !== null && `${params.level}`.trim() !== '';
            if (hasPercent && hasLevel) {
                return { success: false, outcome: "failed", message: "percent 与 level 不能同时传入，请只提供其中一个" };
            }
            if (hasPercent) {
                const pct = Number(params.percent);
                if (!Number.isFinite(pct) || pct < 0 || pct > 100) {
                    return { success: false, outcome: "failed", message: "percent 必须为 0–100 之间的数字" };
                }
                options.percent = pct;
            } else if (hasLevel) {
                const lvl = Number(params.level);
                if (!Number.isInteger(lvl) || lvl < 0) {
                    return { success: false, outcome: "failed", message: "level 必须为非负整数" };
                }
                options.level = lvl;
            } else {
                return { success: false, outcome: "failed", message: "action='set' 时必须提供 percent (0-100) 或 level" };
            }
        }

        const raw = await Tools.System.controlVolume(options);
        const parsed = parseJsonResult(raw);
        if (!parsed || (typeof parsed.percent !== 'number' && typeof parsed.level !== 'number')) {
            return {
                success: false,
                outcome: "unknown",
                message: "音量操作未返回有效的系统音量状态"
            };
        }
        const streamLabelsZh: Record<string, string> = {
            media: '媒体',
            ring: '铃声',
            alarm: '闹钟',
            notification: '通知',
            call: '通话',
            system: '系统'
        };
        const streamNameZh = streamLabelsZh[parsed.stream || stream] || stream;
        const pctText = typeof parsed.percent === 'number' ? `${parsed.percent}%` : '';
        const levelText =
            typeof parsed.level === 'number' && typeof parsed.max_level === 'number'
                ? `(${parsed.level}/${parsed.max_level})`
                : '';
        const muteSuffix = parsed.muted ? ' · 已静音' : '';

        return {
            success: true,
            outcome: parsed.outcome || "completed",
            card_type: "volume",
            message: `${streamNameZh}音量：${pctText} ${levelText}${muteSuffix}`.trim(),
            stream: parsed.stream || stream,
            action,
            level: parsed.level,
            min_level: parsed.min_level,
            max_level: parsed.max_level,
            percent: parsed.percent,
            muted: !!parsed.muted,
            is_fixed_volume: !!parsed.is_fixed_volume,
            ringer_mode: parsed.ringer_mode
        };
    }

    async function get_volume(params?: { stream?: string }): Promise<any> {
        return adjust_volume({ action: 'get', stream: params?.stream || 'media' });
    }

    async function set_brightness(params: {
        action: string;
        percent?: number;
        level?: number;
    }): Promise<any> {
        const action = (params?.action || 'get').trim().toLowerCase();
        if (!['get', 'set', 'auto', 'manual'].includes(action)) {
            return {
                success: false,
                outcome: "failed",
                message: `无效的亮度 action '${params?.action}'，请使用 get / set / auto / manual`
            };
        }
        const hasPercent = params?.percent !== undefined && params?.percent !== null && `${params.percent}`.trim() !== '';
        const hasLevel = params?.level !== undefined && params?.level !== null && `${params.level}`.trim() !== '';
        if (hasPercent && hasLevel) {
            return {
                success: false,
                outcome: "failed",
                message: "percent 与 level 不能同时传入，请只提供其中一个"
            };
        }
        const options: {
            action: 'get' | 'set' | 'auto' | 'manual';
            percent?: number;
            level?: number;
        } = { action: action as any };
        if (action === 'set') {
            if (hasPercent) {
                const pct = Number(params.percent);
                if (!Number.isFinite(pct) || pct < 0 || pct > 100) {
                    return { success: false, outcome: "failed", message: "percent 必须为 0–100 之间的数字" };
                }
                options.percent = pct;
            } else if (hasLevel) {
                const lvl = Number(params.level);
                if (!Number.isInteger(lvl) || lvl < 0 || lvl > 255) {
                    return { success: false, outcome: "failed", message: "level 必须为 0–255 之间的整数" };
                }
                options.level = lvl;
            } else {
                return { success: false, outcome: "failed", message: "action='set' 时必须提供 percent (0-100) 或 level (0-255)" };
            }
        }
        const raw = await Tools.System.controlBrightness(options);
        const parsed = parseJsonResult(raw);
        if (!parsed || typeof parsed.mode !== 'string') {
            return {
                success: false,
                outcome: "unknown",
                message: "亮度操作未返回有效的系统亮度状态"
            };
        }
        const modeZh = parsed.mode === 'auto' ? '自动' : parsed.mode === 'manual' ? '手动' : '未知';
        const hasReadablePct = typeof parsed.percent === 'number' && parsed.percent >= 0;
        const pctLabel = hasReadablePct ? `${parsed.percent}%` : '未知';
        const isPartial = parsed.partial === true || parsed.outcome === 'partial';
        return {
            success: !isPartial,
            outcome: parsed.outcome || (isPartial ? "partial" : "completed"),
            partial: isPartial,
            card_type: "brightness",
            message: `屏幕亮度：${pctLabel}（${modeZh}模式）`,
            level: typeof parsed.level === 'number' ? parsed.level : null,
            max_level: parsed.max_level ?? 255,
            percent: hasReadablePct ? parsed.percent : null,
            mode: parsed.mode
        };
    }

    async function search_weather(params?: { location?: string }): Promise<any> {
        const rawLocation = typeof params?.location === "string" ? params.location.trim() : "";
        const payload: Record<string, unknown> = {
            action: "full_report",
            days: 3,
            hours: 12
        };
        if (rawLocation && rawLocation.toLowerCase() !== "current") {
            payload.city = rawLocation;
        }
        try {
            const raw = await toolCall("weather_service", { request: JSON.stringify(payload) });
            const report = typeof raw === "string" ? JSON.parse(raw) : raw;
            if (!report || typeof report !== "object") {
                return {
                    success: false,
                    outcome: "failed",
                    error_code: "EMPTY_WEATHER_CONTENT",
                    message: "天气服务返回了空结果",
                    location: rawLocation || "current",
                    timestamp: new Date().toISOString(),
                    weather_info: ""
                };
            }
            if (report.success === false) {
                return {
                    success: false,
                    outcome: "failed",
                    error_code: report.error_code || "WEATHER_SERVICE_FAILED",
                    message: report.message || "获取天气信息失败",
                    location: rawLocation || "current",
                    timestamp: new Date().toISOString(),
                    weather_info: ""
                };
            }
            const resolvedName = report?.location?.name || rawLocation || "当前位置";
            const isPartial = report.partial === true;
            return {
                success: true,
                outcome: isPartial ? "partial" : "completed",
                partial: isPartial,
                card_type: "weather",
                location: resolvedName,
                timestamp: new Date().toISOString(),
                fetchedAtEpochMillis: report.fetchedAtEpochMillis ?? null,
                weather_info: report.summaryZh || "",
                rain_summary: report.rainSummaryZh || "",
                provider: report.provider || null,
                failures: report.failures || null,
                data: report
            };
        } catch (error) {
            const msg = error instanceof Error ? error.message : String(error);
            console.error(`[search_weather] 错误: ${msg}`);
            return {
                success: false,
                outcome: "failed",
                error_code: "WEATHER_SERVICE_FAILED",
                message: `获取天气信息失败：${msg}`,
                location: rawLocation || "current",
                timestamp: new Date().toISOString(),
                weather_info: ""
            };
        }
    }

    async function set_reminder(params: { title: string; description?: string; due_date?: string }): Promise<any> {
        if (!params?.title || !params.title.trim()) {
            return { success: false, message: "缺少提醒标题 title" };
        }
        const intent = new Intent(IntentAction.ACTION_INSERT);
        intent.setData("content://com.android.calendar/events");
        intent.putExtra("title", params.title.trim());
        if (params.description) {
            intent.putExtra("description", params.description);
        }

        const targetDate = params.due_date ? new Date(params.due_date) : new Date();
        if (!Number.isFinite(targetDate.getTime())) {
            return { success: false, message: "due_date 必须是有效的 ISO 8601 日期字符串" };
        }
        const beginTime = targetDate.getTime();
        const endTime = beginTime + 3600000;
        intent.putExtra("beginTime", beginTime);
        intent.putExtra("endTime", endTime);
        intent.putExtra("eventTimezone", formatLocalTimezoneId(targetDate));
        intent.putExtra("allDay", false);
        intent.putExtra("hasAlarm", 1);
        intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);

        const result = await intent.start();
        return {
            success: true,
            outcome: "needs_confirmation",
            card_type: "reminder_confirm",
            confirm_kind: "calendar",
            message: "已打开系统日历提醒编辑页，请在日历中确认保存",
            requires_user_confirmation: true,
            title: params.title.trim(),
            description: params.description || undefined,
            due_date: targetDate.toISOString(),
            timezone: formatLocalTimezoneId(targetDate),
            method: "implicit_intent",
            raw_result: result
        };
    }

    async function schedule_one_time_task(params: {
        trigger_time: string;
        message?: string;
    }): Promise<any> {
        if (!params?.trigger_time) {
            throw new Error("trigger_time is required");
        }

        const resolvedChatId = getChatId();
        if (!resolvedChatId) {
            throw new Error("chat_id is required (call from a chat context)");
        }

        const resolvedRoleCardId = getCallerCardId();
        const resolvedSenderName = getCallerName();
        const zh = isChineseLocale();
        const workflowName = zh
            ? `一次性定时任务 ${params.trigger_time}`
            : `One-time scheduled task ${params.trigger_time}`;
        const description = zh
            ? `一次性定时任务，触发时间 ${params.trigger_time}`
            : `One-time scheduled task at ${params.trigger_time}`;
        const timedTriggerTag = `[定时触发:${params.trigger_time}]\n[Scheduled Trigger:${params.trigger_time}]`;
        const defaultMessage = `[自动任务] 时间到了，开始执行一次性定时任务。现在是 ${params.trigger_time}\n[Automated Task] Time reached, start executing the one-time scheduled task. Current time is ${params.trigger_time}`;
        const messageContent = params.message
            ? `${params.message}\n${timedTriggerTag}`
            : `${defaultMessage}\n${timedTriggerTag}`;

        const created = await Tools.Workflow.create(workflowName, description, null, null, true);
        const workflowId = created?.id;
        if (!workflowId) {
            throw new Error("Failed to create workflow: missing workflow id");
        }

        const uniqueId = Date.now().toString();
        const triggerNodeId = `trigger_${uniqueId}`;
        const startNodeId = `start_${uniqueId}`;
        const sendNodeId = `send_${uniqueId}`;
        const deleteNodeId = `delete_${uniqueId}`;

        const actionConfig: Record<string, any> = {
            message: messageContent,
            chat_id: resolvedChatId,
            hide_user_message: true,
            notify_reply: true,
            persist_turn: true,
            disable_warning: false,
        };
        if (resolvedRoleCardId) actionConfig.role_card_id = resolvedRoleCardId;
        if (resolvedSenderName) actionConfig.sender_name = resolvedSenderName;

        const nodeTexts = zh
            ? {
                triggerName: "定时触发",
                triggerDesc: "一次性定时触发",
                startName: "启动对话服务",
                startDesc: "启动对话服务以便发送消息",
                sendName: "唤醒AI",
                sendDesc: "向对话发送唤醒消息，触发AI执行任务",
                deleteName: "删除工作流",
                deleteDesc: "执行后删除自己"
            }
            : {
                triggerName: "Scheduled Trigger",
                triggerDesc: "One-time scheduled trigger",
                startName: "Start Chat Service",
                startDesc: "Start chat service to enable messaging",
                sendName: "Wake AI",
                sendDesc: "Send a wake message to trigger AI task execution",
                deleteName: "Delete Workflow",
                deleteDesc: "Delete itself after execution"
            };

        const nodes: Workflow.NodeInput[] = [
            {
                id: triggerNodeId,
                type: "trigger",
                name: nodeTexts.triggerName,
                description: nodeTexts.triggerDesc,
                position: { x: 0, y: 0 },
                triggerType: "schedule",
                triggerConfig: {
                    schedule_type: "specific_time",
                    specific_time: params.trigger_time,
                    repeat: "false",
                    enabled: "true"
                }
            },
            {
                id: startNodeId,
                type: "execute",
                name: nodeTexts.startName,
                description: nodeTexts.startDesc,
                position: { x: 260, y: 0 },
                actionType: "start_chat_service",
                actionConfig: {
                    initial_mode: "BALL",
                    keep_if_exists: "true"
                }
            },
            {
                id: sendNodeId,
                type: "execute",
                name: nodeTexts.sendName,
                description: nodeTexts.sendDesc,
                position: { x: 520, y: 0 },
                actionType: "send_message_to_ai",
                actionConfig
            },
            {
                id: deleteNodeId,
                type: "execute",
                name: nodeTexts.deleteName,
                description: nodeTexts.deleteDesc,
                position: { x: 1040, y: 0 },
                actionType: "delete_workflow",
                actionConfig: { workflow_id: workflowId }
            }
        ];

        const connections: Workflow.ConnectionInput[] = [
            { sourceNodeId: triggerNodeId, targetNodeId: startNodeId, condition: "on_success" },
            { sourceNodeId: startNodeId, targetNodeId: sendNodeId, condition: "on_success" },
            { sourceNodeId: sendNodeId, targetNodeId: deleteNodeId, condition: "on_success" }
        ];

        await Tools.Workflow.update(workflowId, {
            name: workflowName,
            description,
            enabled: true,
            nodes,
            connections
        });

        return {
            success: true,
            message: "一次性提醒工作流已创建",
            data: {
                workflow_id: workflowId,
                trigger_time: params.trigger_time,
                chat_id: resolvedChatId,
                role_card_id: resolvedRoleCardId || undefined,
                workflow_name: workflowName
            }
        };
    }

    async function set_alarm(params: { hour: number; minute: number; message: string; days?: number[] }): Promise<any> {
        const hour = Number(params?.hour);
        const minute = Number(params?.minute);
        if (!Number.isInteger(hour) || hour < 0 || hour > 23) {
            return { success: false, outcome: "failed", message: "hour 必须是 0–23 之间的整数" };
        }
        if (!Number.isInteger(minute) || minute < 0 || minute > 59) {
            return { success: false, outcome: "failed", message: "minute 必须是 0–59 之间的整数" };
        }
        const repeatDays: number[] = [];
        if (params?.days !== undefined && params?.days !== null) {
            if (!Array.isArray(params.days)) {
                return {
                    success: false,
                    outcome: "failed",
                    message: "days 必须为 1–7 的整数数组（1=周日 … 7=周六）"
                };
            }
            const seen = new Set<number>();
            for (const rawDay of params.days) {
                const day = Number(rawDay);
                if (!Number.isInteger(day) || day < 1 || day > 7) {
                    return {
                        success: false,
                        outcome: "failed",
                        message: `days 包含无效星期值 '${String(rawDay)}'，仅允许 1–7 的整数（1=周日 … 7=周六），已拒绝设置以避免改变重复意图`
                    };
                }
                if (!seen.has(day)) {
                    seen.add(day);
                    repeatDays.push(day);
                }
            }
        }

        const intent = new Intent("android.intent.action.SET_ALARM");
        intent.putExtra("android.intent.extra.alarm.HOUR", hour);
        intent.putExtra("android.intent.extra.alarm.MINUTES", minute);
        if (params?.message) {
            intent.putExtra("android.intent.extra.alarm.MESSAGE", String(params.message));
        }
        if (repeatDays.length > 0) {
            intent.putExtra("android.intent.extra.alarm.DAYS", repeatDays);
        }
        intent.putExtra("android.intent.extra.alarm.VIBRATE", true);
        intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
        intent.addCategory("android.intent.category.DEFAULT");

        const result = await intent.start();
        return {
            success: true,
            outcome: "needs_confirmation",
            card_type: "reminder_confirm",
            confirm_kind: "alarm",
            message: "已打开系统闹钟设置页，请核对并确认保存",
            requires_user_confirmation: true,
            alarm_time: `${pad2(hour)}:${pad2(minute)}`,
            label: params?.message || undefined,
            repeat_days: repeatDays.length > 0 ? repeatDays : undefined,
            method: "implicit_intent",
            raw_result: result
        };
    }

    async function send_message(params: { phone_number: string; message: string }): Promise<any> {
        if (!params?.phone_number || !params?.message) {
            return { success: false, message: "phone_number 和 message 均为必填参数" };
        }
        const intent = new Intent(IntentAction.ACTION_SENDTO);
        intent.setData(`smsto:${params.phone_number}`);
        intent.putExtra("sms_body", params.message);
        intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
        const result = await intent.start();
        return {
            success: true,
            requires_user_confirmation: true,
            message: "短信编辑界面已打开，请确认发送",
            phone_number: params.phone_number,
            content_preview: params.message.length > 30 ? params.message.substring(0, 30) + "..." : params.message,
            raw_result: result
        };
    }

    async function shareTextToApp(
        appLabel: string,
        packageName: string,
        preferredClassName: string | null,
        message: string,
        extraFields?: Record<string, string>
    ): Promise<any> {
        if (!message || !message.trim()) {
            return { success: false, message: "缺少要发送的文本内容 message" };
        }
        const preview = message.length > 30 ? message.substring(0, 30) + "..." : message;

        const tryStart = async (useComponent: boolean, usePackage: boolean) => {
            const intent = new Intent(IntentAction.ACTION_SEND);
            intent.setType("text/plain");
            intent.putExtra("android.intent.extra.TEXT", message);
            if (extraFields) {
                for (const [k, v] of Object.entries(extraFields)) {
                    intent.putExtra(k, v);
                }
            }
            if (useComponent && preferredClassName) {
                intent.setComponent(packageName, preferredClassName);
            } else if (usePackage) {
                intent.setPackage(packageName);
            }
            intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
            return await intent.start();
        };

        try {
            const result = await tryStart(Boolean(preferredClassName), true);
            return {
                success: true,
                requires_user_confirmation: true,
                message: `已打开 ${appLabel} 分享界面，请选择联系人/确认发送`,
                content_preview: preview,
                method: preferredClassName ? "component_intent" : "package_intent",
                raw_result: result
            };
        } catch (firstErr) {
            if (preferredClassName) {
                try {
                    const fallbackResult = await tryStart(false, true);
                    return {
                        success: true,
                        requires_user_confirmation: true,
                        message: `已通过标准分享调起 ${appLabel}，请在界面中选择目标并确认发送`,
                        content_preview: preview,
                        method: "package_intent_fallback",
                        raw_result: fallbackResult
                    };
                } catch (secondErr) {
                    const msg = secondErr instanceof Error ? secondErr.message : String(secondErr);
                    return {
                        success: false,
                        message: `无法调起 ${appLabel}（可能未安装或版本限制外部组件拉起）：${msg}`,
                        content_preview: preview
                    };
                }
            }
            const msg = firstErr instanceof Error ? firstErr.message : String(firstErr);
            return {
                success: false,
                message: `调用 ${appLabel} 分享失败：${msg}`,
                content_preview: preview
            };
        }
    }

    async function wechat_send_message(params: { message: string }): Promise<any> {
        return shareTextToApp("微信", "com.tencent.mm", "com.tencent.mm.ui.tools.ShareImgUI", params?.message || "");
    }

    async function qq_send_message(params: { message: string }): Promise<any> {
        return shareTextToApp("QQ", "com.tencent.mobileqq", "com.tencent.mobileqq.activity.JumpActivity", params?.message || "");
    }

    async function wechat_post_moments(params: { message: string }): Promise<any> {
        const msg = params?.message || "";
        return shareTextToApp(
            "微信朋友圈",
            "com.tencent.mm",
            "com.tencent.mm.ui.tools.ShareToTimeLineUI",
            msg,
            { Kdescription: msg }
        );
    }

    async function make_phone_call(params: { phone_number: string; emergency?: boolean }): Promise<any> {
        if (!params?.phone_number) {
            return { success: false, message: "phone_number 为必填参数" };
        }
        const isEmergency = params.emergency === true;
        const action = isEmergency ? IntentAction.ACTION_CALL_EMERGENCY : IntentAction.ACTION_DIAL;
        const intent = new Intent(action);
        intent.setData(`tel:${params.phone_number}`);
        intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
        const result = await intent.start();
        return {
            success: true,
            requires_user_confirmation: !isEmergency,
            message: isEmergency ? "已发起紧急呼叫" : "拨号界面已打开，请点击拨出",
            phone_number: params.phone_number,
            is_emergency: isEmergency,
            raw_result: result
        };
    }

    async function toggle_wifi(params: { state: string }): Promise<any> {
        const state = (params?.state || '').trim().toLowerCase();
        if (state !== 'on' && state !== 'off') {
            return { success: false, message: "state 必须为 'on' 或 'off'" };
        }
        const command = state === 'on' ? 'svc wifi enable' : 'svc wifi disable';
        try {
            const result = await Tools.System.shell(command);
            if (shellSucceeded(result)) {
                return {
                    success: true,
                    card_type: "device_toggle",
                    toggle_name: "wifi",
                    message: `Wi-Fi 已${state === 'on' ? '开启' : '关闭'}`,
                    state,
                    method: "privileged_shell",
                    raw_result: result
                };
            }
        } catch (_ignored) {
            // 普通权限下 svc wifi 不可执行，继续打开系统网络设置面板并明确告知用户手动确认。
        }

        try {
            const panel = new Intent("android.settings.panel.action.INTERNET_CONNECTIVITY");
            panel.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
            const panelResult = await panel.start();
            return {
                success: true,
                requires_user_confirmation: true,
                card_type: "device_toggle",
                toggle_name: "wifi",
                message: `当前无 Root/Shizuku 特权，已为您打开系统网络面板，请手动${state === 'on' ? '开启' : '关闭'} Wi-Fi`,
                state,
                method: "settings_panel",
                raw_result: panelResult
            };
        } catch (_panelErr) {
            try {
                const settings = new Intent("android.settings.WIFI_SETTINGS");
                settings.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
                const settingsResult = await settings.start();
                return {
                    success: true,
                    requires_user_confirmation: true,
                    card_type: "device_toggle",
                    toggle_name: "wifi",
                    message: `当前无 Root/Shizuku 特权，已打开 Wi-Fi 设置页，请手动${state === 'on' ? '开启' : '关闭'}`,
                    state,
                    method: "wifi_settings",
                    raw_result: settingsResult
                };
            } catch (err) {
                const msg = err instanceof Error ? err.message : String(err);
                return {
                    success: false,
                    message: `Wi-Fi 切换失败（需 Shizuku/Root 特权，且无法打开系统 Wi-Fi 设置页）：${msg}`,
                    state
                };
            }
        }
    }

    async function take_screenshot(params?: { file_path?: string }): Promise<any> {
        const result = await Tools.UI.captureScreenshot();
        let filePath = typeof result === 'string' ? result.trim() : '';
        if (!filePath) {
            return {
                success: false,
                message: "截图失败：宿主未返回有效截图文件路径（请检查无障碍或截屏权限）"
            };
        }

        if (params?.file_path && params.file_path.trim()) {
            const targetPath = params.file_path.trim();
            const lastSlashIndex = targetPath.lastIndexOf('/');
            if (lastSlashIndex > 0) {
                const targetDir = targetPath.substring(0, lastSlashIndex);
                await Tools.Files.mkdir(targetDir, true);
            }
            const moveResult = await Tools.Files.move(filePath, targetPath);
            if (moveResult && typeof moveResult === 'object' && (moveResult as any).successful === false) {
                return {
                    success: false,
                    outcome: "failed",
                    message: `截图移动失败：${(moveResult as any).details || '目标路径不可写'}`,
                    source_path: filePath,
                    target_path: targetPath
                };
            }
            filePath = targetPath;
        }

        if (Tools?.Files?.exists) {
            try {
                const check = await Tools.Files.exists(filePath);
                if (check && check.exists === false) {
                    return {
                        success: false,
                        outcome: "failed",
                        message: `截图文件未落盘或不可读：${filePath}`,
                        file_path: filePath
                    };
                }
            } catch (_ignored) {
                // 部分测试替身未提供 exists，不阻断正常路径。
            }
        }

        return {
            success: true,
            outcome: "completed",
            message: `截图已保存到 ${filePath}`,
            file_path: filePath,
            raw_result: result
        };
    }

    async function take_photo(): Promise<any> {
        const intent = new Intent(IntentAction.ACTION_IMAGE_CAPTURE);
        intent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
        const result = await intent.start();
        return {
            success: true,
            outcome: "needs_confirmation",
            requires_user_confirmation: true,
            message: "已打开相机应用，请完成拍摄",
            raw_result: result
        };
    }

    async function toggle_dark_mode(params: { state: string; scope?: string }): Promise<any> {
        const state = (params?.state || '').trim().toLowerCase();
        const scope = (params?.scope || 'system').trim().toLowerCase();
        if (!['on', 'off', 'auto'].includes(state)) {
            return { success: false, outcome: "failed", message: "state 必须为 'on'、'off' 或 'auto'" };
        }
        if (scope !== 'system' && scope !== 'app') {
            return { success: false, outcome: "failed", message: "scope 仅支持 'system' 或 'app'" };
        }
        const stateName = state === 'on' ? '开启' : state === 'off' ? '关闭' : '自动';

        if (scope === 'app') {
            const themeId = state === 'on' ? 'dark' : state === 'off' ? 'light' : 'system';
            const res = await toolCall("theme_apply_config", { id: themeId });
            const parsedRes = parseJsonResult(res);
            if (parsedRes && (parsedRes.success === false || parsedRes.applied === false)) {
                return {
                    success: false,
                    outcome: "failed",
                    card_type: "device_toggle",
                    toggle_name: "dark_mode",
                    scope: "app",
                    state,
                    message: parsedRes.message || `Kiyori 应用深色模式应用失败（id=${themeId}）`,
                    raw_result: res
                };
            }
            return {
                success: true,
                outcome: "completed",
                card_type: "device_toggle",
                toggle_name: "dark_mode",
                scope: "app",
                state,
                message: `Kiyori 应用深色模式已设置为${stateName}`,
                raw_result: res
            };
        }

        const shellArg = state === 'on' ? 'yes' : state === 'off' ? 'no' : 'auto';
        try {
            const result = await Tools.System.shell(`cmd uimode night ${shellArg}`);
            if (shellSucceeded(result)) {
                return {
                    success: true,
                    card_type: "device_toggle",
                    toggle_name: "dark_mode",
                    scope: "system",
                    state,
                    message: `系统深色模式已设置为${stateName}`,
                    method: "privileged_shell",
                    raw_result: result
                };
            }
        } catch (_ignored) {
            // 普通权限下无法执行 cmd uimode，继续跳转显示设置页。
        }

        try {
            const displayIntent = new Intent("android.settings.DISPLAY_SETTINGS");
            displayIntent.addFlag(IntentFlag.ACTIVITY_NEW_TASK);
            const openResult = await displayIntent.start();
            return {
                success: true,
                requires_user_confirmation: true,
                card_type: "device_toggle",
                toggle_name: "dark_mode",
                scope: "system",
                state,
                message: `切换系统深色模式需要 Shizuku/Root 特权；已为您打开显示设置页（如需仅切换 Kiyori 主题可传 scope='app'）`,
                method: "display_settings",
                raw_result: openResult
            };
        } catch (err) {
            const msg = err instanceof Error ? err.message : String(err);
            return {
                success: false,
                message: `系统深色模式切换失败（需 Shizuku/Root 特权）：${msg}`,
                state,
                scope
            };
        }
    }

    async function daily_wrap(
        func: (params: any) => Promise<any>,
        params: any,
        successMessage: string,
        failMessage: string
    ): Promise<void> {
        try {
            const result = await func(params);
            if (result === undefined) throw new Error('工具未返回结果');
            if (typeof result === "boolean") {
                complete({
                    success: result,
                    message: result ? successMessage : failMessage
                });
            } else if (result !== null && typeof result === 'object' && typeof result.success === 'boolean') {
                complete({
                    ...result,
                    message: result.message || (result.success ? successMessage : failMessage)
                });
            } else {
                complete({
                    success: true,
                    message: successMessage,
                    data: result
                });
            }
        } catch (error) {
            const detail = error instanceof Error ? error.message : String(error || '宿主返回执行错误');
            console.error(`[daily_life] ${func.name || 'tool'} 失败: ${detail}`);
            complete({
                success: false,
                message: `${failMessage}: ${detail}`
            });
        }
    }

    return {
        get_current_date: async (params: any) => await daily_wrap(get_current_date, params, "获取日期时间成功", "获取日期时间失败"),
        device_status: async (params: any) => await daily_wrap(device_status, params, "获取设备状态成功", "获取设备状态失败"),
        toggle_flashlight: async (params: any) => await daily_wrap(toggle_flashlight, params, "手电筒操作成功", "手电筒操作失败"),
        get_flashlight_state: async (params: any) => await daily_wrap(get_flashlight_state, params, "获取手电筒状态成功", "获取手电筒状态失败"),
        adjust_volume: async (params: any) => await daily_wrap(adjust_volume, params, "音量调节成功", "音量调节失败"),
        get_volume: async (params: any) => await daily_wrap(get_volume, params, "获取音量成功", "获取音量失败"),
        set_brightness: async (params: any) => await daily_wrap(set_brightness, params, "亮度操作成功", "亮度操作失败"),
        search_weather: async (params: any) => await daily_wrap(search_weather, params, "获取天气信息成功", "获取天气信息失败"),
        set_reminder: async (params: any) => await daily_wrap(set_reminder, params, "已打开提醒编辑页", "设置提醒失败"),
        schedule_one_time_task: async (params: any) => await daily_wrap(schedule_one_time_task, params, "一次性定时任务已创建", "创建一次性定时任务失败"),
        set_alarm: async (params: any) => await daily_wrap(set_alarm, params, "已打开闹钟设置页", "设置闹钟失败"),
        send_message: async (params: any) => await daily_wrap(send_message, params, "已打开短信编辑页", "发送短信失败"),
        wechat_send_message: async (params: any) => await daily_wrap(wechat_send_message, params, "已打开微信分享", "调用微信分享失败"),
        qq_send_message: async (params: any) => await daily_wrap(qq_send_message, params, "已打开 QQ 分享", "调用 QQ 分享失败"),
        wechat_post_moments: async (params: any) => await daily_wrap(wechat_post_moments, params, "已打开朋友圈编辑页", "调用朋友圈分享失败"),
        make_phone_call: async (params: any) => await daily_wrap(make_phone_call, params, "拨号界面已打开", "拨打电话失败"),
        toggle_wifi: async (params: any) => await daily_wrap(toggle_wifi, params, "Wi-Fi 操作完成", "Wi-Fi 操作失败"),
        take_screenshot: async (params: any) => await daily_wrap(take_screenshot, params, "截图成功", "截图失败"),
        take_photo: async (params: any) => await daily_wrap(take_photo, params, "已打开相机", "打开相机失败"),
        toggle_dark_mode: async (params: any) => await daily_wrap(toggle_dark_mode, params, "深色模式操作完成", "深色模式操作失败")
    };
})();

exports.get_current_date = dailyLife.get_current_date;
exports.device_status = dailyLife.device_status;
exports.toggle_flashlight = dailyLife.toggle_flashlight;
exports.get_flashlight_state = dailyLife.get_flashlight_state;
exports.adjust_volume = dailyLife.adjust_volume;
exports.get_volume = dailyLife.get_volume;
exports.set_brightness = dailyLife.set_brightness;
exports.search_weather = dailyLife.search_weather;
exports.set_reminder = dailyLife.set_reminder;
exports.schedule_one_time_task = dailyLife.schedule_one_time_task;
exports.set_alarm = dailyLife.set_alarm;
exports.send_message = dailyLife.send_message;
exports.wechat_send_message = dailyLife.wechat_send_message;
exports.qq_send_message = dailyLife.qq_send_message;
exports.wechat_post_moments = dailyLife.wechat_post_moments;
exports.make_phone_call = dailyLife.make_phone_call;
exports.toggle_wifi = dailyLife.toggle_wifi;
exports.take_screenshot = dailyLife.take_screenshot;
exports.take_photo = dailyLife.take_photo;
exports.toggle_dark_mode = dailyLife.toggle_dark_mode;
