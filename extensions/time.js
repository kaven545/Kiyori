"use strict";
/* METADATA
{
  "name": "time",
  "version": "1.0.0",
  "api_version": "1.0.0",
  "display_name": {
    "zh": "时间与时区",
    "en": "Time & Time Zones"
  },
  "description": {
    "zh": "获取精确本地时间与时间戳，基于 IANA 时区规则自动处理夏令时换算（如 Asia/Shanghai、America/New_York、Europe/London、UTC），并支持日期时间间隔计算。",
    "en": "Get exact local time and timestamps, convert across IANA world time zones with automatic DST rules (e.g. Asia/Shanghai, America/New_York, Europe/London, UTC), and compute exact & calendar date differences."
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
        "zh": "将指定瞬间（或当前时间）转换为目标时区的日期时间。自动按目标日期的 IANA 夏令时规则计算偏移（例如 America/New_York 夏季 UTC-04:00、冬季 UTC-05:00），也支持固定 UTC 偏移（如 +08:00、-05:00）。",
        "en": "Convert a given instant (or now) to a target time zone using IANA DST rules for that exact date (e.g. America/New_York UTC-04:00 in summer, UTC-05:00 in winter), or an explicit fixed UTC offset (e.g. +08:00, -05:00)."
      },
      "parameters": [
        {
          "name": "target_timezone",
          "description": { "zh": "目标 IANA 时区名或固定偏移，例如 UTC、+08:00、-05:00、Asia/Shanghai、Asia/Tokyo、America/New_York、Europe/London、Australia/Sydney、Asia/Kathmandu。", "en": "Target IANA time zone or fixed offset, e.g. UTC, +08:00, -05:00, Asia/Shanghai, Asia/Tokyo, America/New_York, Europe/London, Australia/Sydney, Asia/Kathmandu." },
          "type": "string",
          "required": true
        },
        {
          "name": "time",
          "description": { "zh": "可选源时间（ISO 8601 字符串、Unix 秒或毫秒时间戳；省略时默认当前时间，非法字符串将报错而不会静默回退）。", "en": "Optional source time (ISO 8601 string, or Unix seconds/milliseconds; defaults to now when omitted; invalid values fail explicitly)." },
          "type": "string",
          "required": false
        }
      ]
    },
    {
      "name": "calculate_date_diff",
      "description": {
        "zh": "计算两个日期时间之间的精确绝对时长（天、小时、分钟、秒、毫秒）及自然日差，end_date 省略时默认与当前时间对比。",
        "en": "Compute exact elapsed duration (days, hours, minutes, seconds, milliseconds) and calendar-day difference between two date/times; end_date defaults to now."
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
    const CITY_TO_IANA = {
        'utc': 'UTC',
        'gmt': 'UTC',
        'z': 'UTC',
        'asia/beijing': 'Asia/Shanghai',
        'beijing': 'Asia/Shanghai',
        'shanghai': 'Asia/Shanghai',
        'china': 'Asia/Shanghai',
        'hong_kong': 'Asia/Hong_Kong',
        'taipei': 'Asia/Taipei',
        'singapore': 'Asia/Singapore',
        'tokyo': 'Asia/Tokyo',
        'jst': 'Asia/Tokyo',
        'seoul': 'Asia/Seoul',
        'kst': 'Asia/Seoul',
        'kolkata': 'Asia/Kolkata',
        'ist': 'Asia/Kolkata',
        'kathmandu': 'Asia/Kathmandu',
        'dubai': 'Asia/Dubai',
        'london': 'Europe/London',
        'paris': 'Europe/Paris',
        'berlin': 'Europe/Berlin',
        'moscow': 'Europe/Moscow',
        'new_york': 'America/New_York',
        'nyc': 'America/New_York',
        'chicago': 'America/Chicago',
        'denver': 'America/Denver',
        'los_angeles': 'America/Los_Angeles',
        'sydney': 'Australia/Sydney',
        'auckland': 'Pacific/Auckland'
    };
    const FIXED_ABBR_OFFSETS_MIN = {
        'utc': 0,
        'gmt': 0,
        'z': 0,
        'cst': 480,
        'est': -300,
        'edt': -240,
        'pst': -480,
        'pdt': -420,
        'cet': 60,
        'cest': 120,
        'bst': 60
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
    function parseFixedOffsetMinutes(tz) {
        const normalized = tz.trim().toLowerCase().replace(/\s+/g, '_');
        if (Object.prototype.hasOwnProperty.call(FIXED_ABBR_OFFSETS_MIN, normalized)) {
            return FIXED_ABBR_OFFSETS_MIN[normalized];
        }
        const stripped = normalized.replace(/^(?:utc|gmt)/, '');
        const m = /^([+-])(\d{1,2})(?::?(\d{2}))?$/.exec(stripped);
        if (!m)
            return null;
        const sign = m[1] === '-' ? -1 : 1;
        const hours = parseInt(m[2], 10);
        const mins = m[3] ? parseInt(m[3], 10) : 0;
        if (hours > 18 || mins > 59 || (hours === 18 && mins > 0))
            return null;
        return sign * (hours * 60 + mins);
    }
    function parseFlexibleDate(input) {
        if (input === undefined || input === null)
            return new Date();
        const raw = String(input).trim();
        if (!raw)
            return new Date();
        if (/^-?\d{1,16}$/.test(raw)) {
            const absDigits = raw.startsWith('-') ? raw.slice(1) : raw;
            const n = Number(raw);
            const ms = absDigits.length <= 10 ? n * 1000 : n;
            const d = new Date(ms);
            if (!Number.isFinite(d.getTime())) {
                throw new Error(`无效的时间戳: '${raw}'`);
            }
            return d;
        }
        const parsed = new Date(raw);
        if (!Number.isFinite(parsed.getTime())) {
            throw new Error(`无法解析日期时间: '${raw}'`);
        }
        return parsed;
    }
    function convertWithIntlFallback(sourceDate, ianaZone, originalTarget) {
        if (typeof Intl === 'undefined' || typeof Intl.DateTimeFormat !== 'function') {
            return null;
        }
        try {
            const dtf = new Intl.DateTimeFormat('en-US', {
                timeZone: ianaZone,
                year: 'numeric',
                month: '2-digit',
                day: '2-digit',
                hour: '2-digit',
                minute: '2-digit',
                second: '2-digit',
                hourCycle: 'h23',
                weekday: 'short'
            });
            const parts = dtf.formatToParts(sourceDate);
            const get = (type) => parts.find(p => p.type === type)?.value ?? '';
            const year = Number(get('year'));
            const month = Number(get('month'));
            const day = Number(get('day'));
            const hour = Number(get('hour')) % 24;
            const minute = Number(get('minute'));
            const second = Number(get('second'));
            if (!Number.isFinite(year) || !Number.isFinite(month) || !Number.isFinite(day)) {
                return null;
            }
            const asUtcMs = Date.UTC(year, month - 1, day, hour, minute, second);
            const sourceSecMs = Math.floor(sourceDate.getTime() / 1000) * 1000;
            const offsetMin = Math.round((asUtcMs - sourceSecMs) / 60000);
            const offsetStr = formatOffsetString(offsetMin);
            const datePart = `${year.toString().padStart(4, '0')}-${pad(month)}-${pad(day)}`;
            const timePart = `${pad(hour)}:${pad(minute)}:${pad(second)}`;
            const weekdayMap = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
            const weekdayIndex = weekdayMap[get('weekday')] ?? new Date(asUtcMs).getUTCDay();
            // Compare Jan 1 and Jul 1 offsets to infer DST status in fallback mode
            const janDate = new Date(Date.UTC(year, 0, 1, 12, 0, 0));
            const julDate = new Date(Date.UTC(year, 6, 1, 12, 0, 0));
            const offsetAt = (d) => {
                const ps = dtf.formatToParts(d);
                const g = (t) => Number(ps.find(p => p.type === t)?.value ?? 0);
                return Math.round((Date.UTC(g('year'), g('month') - 1, g('day'), g('hour') % 24, g('minute'), g('second')) - d.getTime()) / 60000);
            };
            const stdOffset = Math.min(offsetAt(janDate), offsetAt(julDate));
            const isDst = offsetMin > stdOffset;
            return {
                source_iso: sourceDate.toISOString(),
                target_timezone: originalTarget,
                iana_timezone: ianaZone,
                utc_offset: offsetStr,
                is_dst: isDst,
                formatted: `${datePart} ${timePart}`,
                iso_with_offset: `${datePart}T${timePart}${offsetStr}`,
                weekday: formatWeekday(weekdayIndex),
                timestamp: sourceDate.getTime()
            };
        }
        catch (_e) {
            return null;
        }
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
        const targetTz = String(params.target_timezone).trim();
        const rawTime = params.time !== undefined && params.time !== null ? String(params.time).trim() : '';
        // 1. 优先使用 Android 原生 java.time.ZoneId / ZoneRules（真实 IANA 夏令时规则，不依赖 QuickJS Intl）。
        if (typeof Tools !== 'undefined' && Tools?.System && typeof Tools.System.convertTimezone === 'function') {
            const raw = await Tools.System.convertTimezone({
                target_timezone: targetTz,
                time: rawTime || undefined
            });
            const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
            if (!parsed || typeof parsed !== 'object' || !parsed.formatted || !parsed.utc_offset) {
                throw new Error(`原生时区转换返回无效数据: ${String(raw)}`);
            }
            const weekdayIndex = typeof parsed.weekday_index === 'number' ? parsed.weekday_index : 0;
            const result = {
                source_iso: parsed.source_iso,
                target_timezone: parsed.target_timezone || targetTz,
                iana_timezone: parsed.iana_timezone || targetTz,
                utc_offset: parsed.utc_offset,
                is_dst: !!parsed.is_dst,
                formatted: parsed.formatted,
                iso_with_offset: parsed.iso_with_offset,
                weekday: formatWeekday(weekdayIndex),
                timestamp: parsed.timestamp
            };
            if (parsed.note)
                result.note = parsed.note;
            return result;
        }
        // 2. 离线/无原生桥环境：先验证源时间，再处理显式固定偏移，或使用宿主 Intl IANA 规则计算夏令时。
        const sourceDate = parseFlexibleDate(rawTime || undefined);
        const normalizedKey = targetTz.toLowerCase().replace(/\s+/g, '_');
        const fixedOffsetMin = parseFixedOffsetMinutes(targetTz);
        if (fixedOffsetMin !== null) {
            const shifted = new Date(sourceDate.getTime() + fixedOffsetMin * 60000);
            const offsetStr = formatOffsetString(fixedOffsetMin);
            const datePart = `${shifted.getUTCFullYear()}-${pad(shifted.getUTCMonth() + 1)}-${pad(shifted.getUTCDate())}`;
            const timePart = `${pad(shifted.getUTCHours())}:${pad(shifted.getUTCMinutes())}:${pad(shifted.getUTCSeconds())}`;
            const result = {
                source_iso: sourceDate.toISOString(),
                target_timezone: targetTz,
                iana_timezone: offsetStr === '+00:00' ? 'UTC' : offsetStr,
                utc_offset: offsetStr,
                is_dst: false,
                formatted: `${datePart} ${timePart}`,
                iso_with_offset: `${datePart}T${timePart}${offsetStr}`,
                weekday: formatWeekday(shifted.getUTCDay()),
                timestamp: sourceDate.getTime()
            };
            if (normalizedKey === 'cst') {
                result.note = "CST is ambiguous; preserved legacy China Standard Time (+08:00). Prefer IANA names like Asia/Shanghai or America/Chicago.";
            }
            return result;
        }
        const ianaCandidate = CITY_TO_IANA[normalizedKey] || targetTz;
        const intlResult = convertWithIntlFallback(sourceDate, ianaCandidate, targetTz);
        if (intlResult !== null) {
            return intlResult;
        }
        throw new Error(`不支持的时区格式 '${targetTz}'。请使用 IANA 时区名（如 Asia/Shanghai、America/New_York、Europe/London）或固定偏移（如 +08:00、-05:00）。`);
    }
    async function calculate_date_diff(params) {
        if (!params?.start_date || !String(params.start_date).trim()) {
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
        // 独立提供本地自然日差（不改变精确绝对时长 breakdown / total_days）
        const startMidnight = Date.UTC(start.getFullYear(), start.getMonth(), start.getDate());
        const endMidnight = Date.UTC(end.getFullYear(), end.getMonth(), end.getDate());
        const calendarDayDiff = Math.round((endMidnight - startMidnight) / 86400000);
        return {
            start_iso: start.toISOString(),
            end_iso: end.toISOString(),
            direction,
            diff_ms: diffMs,
            total_days: Number((diffMs / 86400000).toFixed(4)),
            calendar_day_diff: calendarDayDiff,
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
