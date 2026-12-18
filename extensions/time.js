"use strict";
/* METADATA
{
  "name": "time",
  "version": "1.0.0",
  "api_version": "1.0.0",
  "display_name": {
    "zh": "时间与时区",
    "en": "Time & Timezone"
  },
  "description": {
    "zh": "获取精确本地时间与时间戳，支持跨时区换算（如北京时间/UTC/纽约/东京/伦敦）与日期天数/时长间隔计算。",
    "en": "Get exact local time and timestamps, convert across world timezones (e.g. Asia/Shanghai, UTC, America/New_York, Asia/Tokyo), and compute date/time differences."
  },
  "enabledByDefault": true,
  "category": "Life",
  "tools": [
    {
      "name": "get_time",
      "description": {
        "zh": "返回当前毫秒时间戳、ISO 8601 时间、本地时区偏移、本地日期时间及拆分后的年月日星期时分秒。",
        "en": "Return current Unix timestamp (ms), ISO 8601 string, local UTC offset, local date-time, and structured date/time fields."
      },
      "parameters": []
    },
    {
      "name": "format_time",
      "description": {
        "zh": "返回当前日期、星期、ISO 时间以及标准 12 小时制和 24 小时制时间字符串。",
        "en": "Return current date, weekday, ISO time, and formatted 12-hour and 24-hour time strings."
      },
      "parameters": []
    },
    {
      "name": "convert_timezone",
      "description": {
        "zh": "将指定时间（或当前时间）转换为目标时区的日期时间。支持 UTC 偏移（如 +08:00、-05:00）与常见城市/IANA 名称（如 Asia/Shanghai、Asia/Tokyo、UTC、America/New_York、Europe/London）。",
        "en": "Convert a given timestamp/date (or now) to a target timezone. Accepts UTC offsets (e.g. +08:00, -05:00) and common IANA/city names (e.g. Asia/Shanghai, Asia/Tokyo, UTC, America/New_York, Europe/London)."
      },
      "parameters": [
        {
          "name": "target_timezone",
          "description": { "zh": "目标时区，例如 UTC、+08:00、-05:00、Asia/Shanghai、Asia/Tokyo、America/New_York、Europe/London。", "en": "Target timezone: e.g. UTC, +08:00, -05:00, Asia/Shanghai, Asia/Tokyo, America/New_York, Europe/London." },
          "type": "string",
          "required": true
        },
        {
          "name": "time",
          "description": { "zh": "可选源时间（ISO 8601 字符串或毫秒时间戳，留空默认当前时间）。", "en": "Optional source time (ISO 8601 string or epoch ms; defaults to current time)." },
          "type": "string",
          "required": false
        }
      ]
    },
    {
      "name": "calculate_date_diff",
      "description": {
        "zh": "计算两个日期时间之间的精确间隔（天、小时、分钟、秒与总毫秒数），end_date 留空时默认与当前时间对比。",
        "en": "Compute exact duration between two date/times (days, hours, minutes, seconds, total milliseconds); end_date defaults to now."
      },
      "parameters": [
        {
          "name": "start_date",
          "description": { "zh": "起始日期时间（如 2026-01-01 或 2026-01-01T08:00:00+08:00）。", "en": "Start date/time (e.g. 2026-01-01 or 2026-01-01T08:00:00+08:00)." },
          "type": "string",
          "required": true
        },
        {
          "name": "end_date",
          "description": { "zh": "结束日期时间（可选，默认当前时间）。", "en": "End date/time (optional; defaults to current time)." },
          "type": "string",
          "required": false
        }
      ]
    }
  ]
}*/
const timePackage = (function () {
    const WEEKDAYS_ZH = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'];
    const WEEKDAYS_EN = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
    const TIMEZONE_OFFSETS_MIN = {
        'utc': 0,
        'gmt': 0,
        'z': 0,
        'asia/shanghai': 480,
        'asia/beijing': 480,
        'asia/chongqing': 480,
        'asia/hong_kong': 480,
        'asia/taipei': 480,
        'asia/singapore': 480,
        'cst': 480,
        'beijing': 480,
        'shanghai': 480,
        'asia/tokyo': 540,
        'asia/seoul': 540,
        'jst': 540,
        'kst': 540,
        'tokyo': 540,
        'seoul': 540,
        'asia/kolkata': 330,
        'ist': 330,
        'asia/dubai': 240,
        'europe/london': 0,
        'london': 0,
        'europe/paris': 60,
        'europe/berlin': 60,
        'cet': 60,
        'europe/moscow': 180,
        'america/new_york': -300,
        'new_york': -300,
        'est': -300,
        'edt': -240,
        'america/chicago': -360,
        'america/denver': -420,
        'america/los_angeles': -480,
        'los_angeles': -480,
        'pst': -480,
        'pdt': -420,
        'australia/sydney': 600,
        'pacific/auckland': 720
    };
    const pad = (n) => n.toString().padStart(2, '0');
    function isChineseLocale() {
        const lang = typeof getLang === 'function' ? String(getLang() || '') : '';
        return lang.toLowerCase().startsWith('zh');
    }
    function formatWeekday(dayIndex) {
        const list = isChineseLocale() ? WEEKDAYS_ZH : WEEKDAYS_EN;
        return list[dayIndex] ?? WEEKDAYS_EN[dayIndex];
    }
    function formatOffsetString(offsetMinutes) {
        const sign = offsetMinutes >= 0 ? '+' : '-';
        const abs = Math.abs(offsetMinutes);
        return `${sign}${pad(Math.floor(abs / 60))}:${pad(abs % 60)}`;
    }
    function formatLocalDateTime(date) {
        return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
    }
    function parseTimezoneOffsetMinutes(tz) {
        const normalized = tz.trim().toLowerCase().replace(/\s+/g, '_');
        if (Object.prototype.hasOwnProperty.call(TIMEZONE_OFFSETS_MIN, normalized)) {
            return TIMEZONE_OFFSETS_MIN[normalized];
        }
        const stripped = normalized.replace(/^(?:utc|gmt)/, '');
        const m = /^([+-])(\d{1,2})(?::?(\d{2}))?$/.exec(stripped);
        if (!m)
            return null;
        const sign = m[1] === '-' ? -1 : 1;
        const hours = parseInt(m[2], 10);
        const mins = m[3] ? parseInt(m[3], 10) : 0;
        if (hours > 14 || mins > 59)
            return null;
        return sign * (hours * 60 + mins);
    }
    function parseFlexibleDate(input) {
        if (!input || !String(input).trim())
            return new Date();
        const raw = String(input).trim();
        if (/^-?\d{10,13}$/.test(raw)) {
            const n = Number(raw);
            return new Date(raw.length <= 10 ? n * 1000 : n);
        }
        const parsed = new Date(raw);
        if (!Number.isFinite(parsed.getTime())) {
            throw new Error(`无法解析日期时间: '${raw}'`);
        }
        return parsed;
    }
    async function get_time() {
        const now = new Date();
        const localOffsetMin = -now.getTimezoneOffset();
        return {
            timestamp: now.getTime(),
            iso: now.toISOString(),
            utcOffset: formatOffsetString(localOffsetMin),
            local: formatLocalDateTime(now),
            date: {
                year: now.getFullYear(),
                month: now.getMonth() + 1,
                day: now.getDate(),
                weekday: formatWeekday(now.getDay()),
                weekdayIndex: now.getDay()
            },
            time: {
                hours: now.getHours(),
                minutes: now.getMinutes(),
                seconds: now.getSeconds()
            }
        };
    }
    async function format_time() {
        const now = new Date();
        const hours = now.getHours();
        const minutes = now.getMinutes();
        const seconds = now.getSeconds();
        const time24h = `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`;
        const suffix = hours >= 12 ? 'PM' : 'AM';
        const hour12 = hours % 12 === 0 ? 12 : hours % 12;
        const time12h = `${pad(hour12)}:${pad(minutes)}:${pad(seconds)} ${suffix}`;
        return {
            iso: now.toISOString(),
            date: `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`,
            weekday: formatWeekday(now.getDay()),
            time24h,
            time12h
        };
    }
    async function convert_timezone(params) {
        if (!params?.target_timezone || !String(params.target_timezone).trim()) {
            throw new Error("target_timezone 为必填参数");
        }
        const offsetMin = parseTimezoneOffsetMinutes(params.target_timezone);
        if (offsetMin === null) {
            throw new Error(`不支持的时区格式 '${params.target_timezone}'。请使用如 +08:00、-05:00、UTC、Asia/Shanghai、America/New_York 等格式。`);
        }
        const sourceDate = parseFlexibleDate(params.time);
        const shifted = new Date(sourceDate.getTime() + offsetMin * 60000);
        const offsetStr = formatOffsetString(offsetMin);
        const datePart = `${shifted.getUTCFullYear()}-${pad(shifted.getUTCMonth() + 1)}-${pad(shifted.getUTCDate())}`;
        const timePart = `${pad(shifted.getUTCHours())}:${pad(shifted.getUTCMinutes())}:${pad(shifted.getUTCSeconds())}`;
        return {
            source_iso: sourceDate.toISOString(),
            target_timezone: params.target_timezone.trim(),
            utc_offset: offsetStr,
            formatted: `${datePart} ${timePart}`,
            iso_with_offset: `${datePart}T${timePart}${offsetStr}`,
            weekday: formatWeekday(shifted.getUTCDay()),
            timestamp: sourceDate.getTime()
        };
    }
    async function calculate_date_diff(params) {
        if (!params?.start_date) {
            throw new Error("start_date 为必填参数");
        }
        const start = parseFlexibleDate(params.start_date);
        const end = parseFlexibleDate(params.end_date);
        const diffMs = end.getTime() - start.getTime();
        const direction = diffMs >= 0 ? 'future' : 'past';
        const absMs = Math.abs(diffMs);
        const totalSeconds = Math.floor(absMs / 1000);
        const days = Math.floor(totalSeconds / 86400);
        const hours = Math.floor((totalSeconds % 86400) / 3600);
        const minutes = Math.floor((totalSeconds % 3600) / 60);
        const seconds = totalSeconds % 60;
        return {
            start_iso: start.toISOString(),
            end_iso: end.toISOString(),
            direction,
            diff_ms: diffMs,
            total_days: Number((diffMs / 86400000).toFixed(4)),
            total_hours: Number((diffMs / 3600000).toFixed(2)),
            breakdown: { days, hours, minutes, seconds },
            human_readable: isChineseLocale()
                ? `${diffMs < 0 ? '早了 ' : ''}${days} 天 ${hours} 小时 ${minutes} 分钟 ${seconds} 秒`
                : `${diffMs < 0 ? '-' : ''}${days}d ${hours}h ${minutes}m ${seconds}s`
        };
    }
    return {
        get_time,
        format_time,
        convert_timezone,
        calculate_date_diff
    };
})();
exports.get_time = timePackage.get_time;
exports.format_time = timePackage.format_time;
exports.convert_timezone = timePackage.convert_timezone;
exports.calculate_date_diff = timePackage.calculate_date_diff;
