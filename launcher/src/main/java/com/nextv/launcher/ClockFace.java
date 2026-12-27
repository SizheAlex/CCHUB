package com.nextv.launcher;

import java.util.Locale;

/**
 * 左上角的时间块：问候、时刻、公历日期和农历。
 * 问候按小时分段：午夜时分 0–4、清晨 5–6、早安 7–8、上午好 9–10、中午好 11–12、下午好 13–17、晚上好 18–23。
 */
final class ClockFace {
    private static final String[] WEEK = {"", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"};
    private static final String[] MONTH = {"", "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊"};
    private static final String[] NUM = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十"};

    final String greeting;
    final String time;
    final String date;
    final String lunar;

    ClockFace(String greeting, String time, String date, String lunar) {
        this.greeting = greeting;
        this.time = time;
        this.date = date;
        this.lunar = lunar;
    }

    static String greeting(int hour) {
        if (hour < 5) {
            return "午夜时分";
        }
        if (hour < 7) {
            return "清晨";
        }
        if (hour < 9) {
            return "早安";
        }
        if (hour < 11) {
            return "上午好";
        }
        if (hour < 13) {
            return "中午好";
        }
        if (hour < 18) {
            return "下午好";
        }
        return "晚上好";
    }

    static String timeText(int hour, int minute) {
        return String.format(Locale.US, "%02d:%02d", hour, minute);
    }

    /** dayOfWeek 用 {@link java.util.Calendar} 的取值，周日是 1。 */
    static String dateLine(int month, int day, int dayOfWeek) {
        String week = dayOfWeek >= 1 && dayOfWeek <= 7 ? WEEK[dayOfWeek] : "";
        return month + "月" + day + "日 " + week;
    }

    /** month 从 1 起，正月是 1，冬月是 11，腊月是 12。 */
    static String lunarLine(int month, boolean leap, int day) {
        if (month < 1 || month > 12 || day < 1 || day > 30) {
            return "农历";
        }
        return "农历 " + (leap ? "闰" : "") + MONTH[month] + "月" + lunarDay(day);
    }

    private static String lunarDay(int day) {
        if (day <= 10) {
            return "初" + NUM[day];
        }
        if (day < 20) {
            return "十" + NUM[day - 10];
        }
        if (day == 20) {
            return "二十";
        }
        if (day < 30) {
            return "廿" + NUM[day - 20];
        }
        return "三十";
    }
}
