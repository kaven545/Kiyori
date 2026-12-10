"use strict";
/* METADATA
{
  name: time
  version: "1.0.0"
  api_version: "1.0.0"

  display_name: {
    zh: "时间"
    en: "Time"
  }
  description: {
    zh: "获取当前本地时间、日期、星期和时间戳，或返回标准 12/24 小时格式。"
    en: "Return the current local date, weekday, timestamp, and structured time, or standard 12-hour and 24-hour formats."
  }
  enabledByDefault: true
  category: "Utility"
  tools: [
    {
      name: get_time
      description: {
        zh: "返回当前时间戳、ISO 时间、本地日期时间及拆分后的日期和时间字段。"
        en: "Return the current timestamp, ISO and local date-time strings, plus structured date and time fields."
      }
      parameters: []
    },
    {
      name: format_time
      description: {
        zh: "返回当前日期、ISO 时间以及 12 小时制和 24 小时制时间字符串。"
        en: "Return the current date, ISO time, and 12-hour and 24-hour time strings."
      }
      parameters: []
    }
  ]
}*/
const timePackage = (function () {
    const WEEKDAYS_ZH = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'];
    const WEEKDAYS_EN = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
    const pad = (n) => n.toString().padStart(2, '0');
    function isChineseLocale() {
        const lang = typeof getLang === 'function' ? String(getLang() || '') : '';
        return lang.toLowerCase().startsWith('zh');
    }
    function formatWeekday(date) {
        // QuickJS 不含 ECMA-402 Intl 实现，toLocaleDateString 会忽略 options 并返回日期字符串，
        // 因此直接基于 getDay() 映射星期名称，避免返回 "MM/DD/YYYY"。
        const list = isChineseLocale() ? WEEKDAYS_ZH : WEEKDAYS_EN;
        return list[date.getDay()] ?? WEEKDAYS_EN[date.getDay()];
    }
    function formatLocalDateTime(date) {
        const year = date.getFullYear();
        const month = pad(date.getMonth() + 1);
        const day = pad(date.getDate());
        const hours = pad(date.getHours());
        const minutes = pad(date.getMinutes());
        const seconds = pad(date.getSeconds());
        return `${year}-${month}-${day} ${hours}:${minutes}:${seconds}`;
    }
    async function get_time() {
        const now = new Date();
        return {
            timestamp: now.getTime(),
            iso: now.toISOString(),
            local: formatLocalDateTime(now),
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
            weekday: formatWeekday(now),
            time24h,
            time12h
        };
    }
    return {
        get_time,
        format_time
    };
})();
// 逐个导出
exports.get_time = timePackage.get_time;
exports.format_time = timePackage.format_time;
