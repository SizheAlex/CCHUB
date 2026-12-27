package com.nextv.launcher;

import android.content.Context;

/**
 * 文案查找的唯一入口。
 * <p>
 * 不直接调 {@code Context.getString}：它是 final 的，纯 JVM 单测里的 android.jar 桩会让它返回 null；
 * 走 {@code getResources()} 则测试可以换一份读 strings.xml 的 Resources（见测试里的 FakeContext），
 * 断言的就是真实文案。将来要做运行时切换语言，也只需改这里。
 */
final class Text {
    private Text() {
    }

    static String of(Context context, int id) {
        return context.getResources().getString(id);
    }

    static String of(Context context, int id, Object... args) {
        return context.getResources().getString(id, args);
    }
}
