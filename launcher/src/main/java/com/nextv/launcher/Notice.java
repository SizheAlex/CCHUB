package com.nextv.launcher;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

/**
 * 统一的用户提示与日志出口。
 * <p>
 * 日志按模块分 TAG（{@code NexTV/Play}、{@code NexTV/Disk}…），排查时可以只看一类：
 * {@code adb logcat -s NexTV/Disk:V}。失败一律用 {@link #warn}，正常流程用 {@link #info}。
 * <p>
 * 提示只走 Toast 一个出口，方便将来换成自绘的提示条。
 */
final class Notice {
    /** 播放流程：探测、选源、换源、续播。 */
    static final String PLAY = "NexTV/Play";
    /** 夸克网盘：授权、转存、cookie 同步。 */
    static final String DISK = "NexTV/Disk";
    /** 历史、收藏、已转存等本地数据。 */
    static final String DATA = "NexTV/Data";
    /** 海报、背景图、豆瓣。 */
    static final String ART = "NexTV/Art";
    /** 订阅源、搜索、分类。 */
    static final String SOURCE = "NexTV/Source";
    /** 播放器内核（VideoView 状态）。 */
    static final String PLAYER = "NexTV/Player";
    /** 启动器壳：生命周期、按键、应用列表。 */
    static final String SHELL = "NexTV/Shell";
    /** 内核加载。 */
    static final String KERNEL = "NexTV/Kernel";

    private Notice() {
    }

    static void info(String tag, String message) {
        Log.i(tag, message);
    }

    static void warn(String tag, String message) {
        Log.w(tag, message);
    }

    static void warn(String tag, String message, Throwable error) {
        Log.w(tag, message + ": " + (error == null ? "?" : error.getClass().getSimpleName()
                + (error.getMessage() == null ? "" : " " + error.getMessage())));
    }

    /** 短提示：操作性反馈（"已加入收藏"）。 */
    static void brief(Context context, CharSequence message) {
        if (context == null || message == null || message.length() == 0) {
            return;
        }
        show(Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_SHORT));
    }

    /** 长提示：需要用户看清的错误（"当前网络下取不到…"）。 */
    static void alert(Context context, CharSequence message) {
        if (context == null || message == null || message.length() == 0) {
            return;
        }
        show(Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG));
    }

    /** JVM 单测里 Toast.makeText 是返回 null 的桩，判一下空就能让走到提示的流程照常跑。 */
    private static void show(Toast toast) {
        if (toast != null) {
            toast.show();
        }
    }
}
