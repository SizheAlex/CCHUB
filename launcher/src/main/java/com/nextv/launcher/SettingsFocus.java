package com.nextv.launcher;

/** 设置列表的焦点步进。禁用行直接跳过，两端停住。 */
final class SettingsFocus {
    private SettingsFocus() {
    }

    static int step(int focus, int direction, int count, boolean[] enabled) {
        if (count <= 0 || direction == 0) {
            return Math.max(0, focus);
        }
        int next = focus + direction;
        while (next >= 0 && next < count && !isEnabled(enabled, next)) {
            next += direction;
        }
        if (next < 0 || next >= count) {
            return clamp(focus, count, enabled);
        }
        return next;
    }

    static int clamp(int focus, int count, boolean[] enabled) {
        if (count <= 0) {
            return 0;
        }
        int next = Math.max(0, Math.min(focus, count - 1));
        if (isEnabled(enabled, next)) {
            return next;
        }
        int down = step(next, 1, count, enabled);
        if (isEnabled(enabled, down)) {
            return down;
        }
        return step(next, -1, count, enabled);
    }

    static boolean isEnabled(boolean[] enabled, int index) {
        return enabled == null || index < 0 || index >= enabled.length || enabled[index];
    }
}
