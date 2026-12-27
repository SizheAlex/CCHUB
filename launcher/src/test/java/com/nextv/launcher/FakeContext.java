package com.nextv.launcher;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Resources;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯 JVM 单测用的最小 Context：提供 filesDir、applicationContext、内存 SharedPreferences，以及能真正取到文案的 getString。
 * <p>
 * 依赖 build.gradle 里的 {@code unitTests.returnDefaultValues = true}，让 ContextWrapper(null) 的其它方法变成空操作。
 * getString 的实现：反射读 {@code R.string} 的全部常量得到 id → 名字，再从仓库里的 strings.xml 读名字 → 文案，
 * 这样测试断言的是真实文案，改了资源文件测试会跟着变，不必在测试里再抄一份。
 */
final class FakeContext extends ContextWrapper {
    private static final Map<Integer, String> NAMES = new HashMap<Integer, String>();
    private static final Map<String, String> VALUES = new HashMap<String, String>();

    static {
        try {
            for (Field field : R.string.class.getFields()) {
                if (Modifier.isStatic(field.getModifiers()) && field.getType() == int.class) {
                    NAMES.put(field.getInt(null), field.getName());
                }
            }
        } catch (Throwable ignored) {
        }
        File xml = locateStrings();
        if (xml != null) {
            try {
                String text = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
                Matcher m = Pattern.compile("<string name=\"([a-z_0-9]+)\">(.*?)</string>").matcher(text);
                while (m.find()) {
                    VALUES.put(m.group(1), unescape(m.group(2)));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private final File files;

    FakeContext(File files) {
        super(null);
        this.files = files;
    }

    @Override
    public File getFilesDir() {
        return files;
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    private final Map<String, SharedPreferences> prefs = new HashMap<String, SharedPreferences>();

    /** 每个名字一份内存 SharedPreferences，进程内持久。 */
    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        SharedPreferences found = prefs.get(name);
        if (found == null) {
            found = new FakePrefs();
            prefs.put(name, found);
        }
        return found;
    }

    /**
     * Context.getString 是 final 的，它内部走 getResources().getString(id)；这里换掉 Resources。
     * 父类构造参数全传 null，在 returnDefaultValues 下不会抛。
     */
    @Override
    public Resources getResources() {
        return resources;
    }

    private final Resources resources = new Resources(null, null, null) {
        @Override
        public String getString(int id) {
            return lookup(id);
        }

        @Override
        public String getString(int id, Object... args) {
            return String.format(lookup(id), args);
        }

        @Override
        public CharSequence getText(int id) {
            return lookup(id);
        }
    };

    static String lookup(int id) {
        String name = NAMES.get(id);
        String value = name == null ? null : VALUES.get(name);
        if (value == null) {
            throw new IllegalArgumentException("FakeContext has no string for id " + id + " (" + name + ")");
        }
        return value;
    }

    /**
     * 单测的工作目录是 Gradle 模块目录（tvbox/app），向上找仓库根目录下的 app/src/main/res/values/strings.xml。
     * tvbox/app/src/main/res 里也有一份 TVBox 自己的 strings.xml，用 nextv_app_name 这个键区分。
     */
    private static File locateStrings() {
        File dir = new File("").getAbsoluteFile();
        for (int i = 0; i < 6 && dir != null; i++) {
            // launcher 资源已迁到 :launcher 模块，先找它；兼容从仓库根或从模块目录启动的测试。
            File candidate = new File(dir, "NexTVDock/launcher/src/main/res/values/strings.xml");
            if (candidate.isFile() && hasMarker(candidate)) {
                return candidate;
            }
            candidate = new File(dir, "launcher/src/main/res/values/strings.xml");
            if (candidate.isFile() && hasMarker(candidate)) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static boolean hasMarker(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains("nextv_app_name");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String unescape(String raw) {
        String value = raw.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("\\'", "'");
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        return value;
    }
}
