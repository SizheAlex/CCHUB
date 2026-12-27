package com.nextv.launcher;


import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * 一个 JSON 文件的读写。PlayHistory / Starred / QuarkShelf 共用，保证三件事：
 * <ul>
 *   <li>写入是原子的：先写 .part，fsync，再 rename 覆盖，中途崩溃不会留下半个文件；</li>
 *   <li>读取损坏时不会静默返回空：坏文件改名为 .corrupt 并打日志，调用方拿到 null 可以决定是否保留旧数据；</li>
 *   <li>文件句柄一定关闭。</li>
 * </ul>
 * 调用方自己负责并发控制（这里不加锁）。
 */
final class JsonFile {

    private final File file;

    JsonFile(File file) {
        this.file = file;
    }

    File file() {
        return file;
    }

    boolean exists() {
        return file.isFile();
    }

    /** @return 文件内容；文件不存在时返回空数组；文件损坏时返回 null。 */
    JSONArray readArray() {
        String text = readText();
        if (text == null) {
            return file.isFile() ? null : new JSONArray();
        }
        try {
            return new JSONArray(text);
        } catch (Exception error) {
            quarantine(error);
            return null;
        }
    }

    /** @return 文件内容；文件不存在时返回空对象；文件损坏时返回 null。 */
    JSONObject readObject() {
        String text = readText();
        if (text == null) {
            return file.isFile() ? null : new JSONObject();
        }
        try {
            return new JSONObject(text);
        } catch (Exception error) {
            quarantine(error);
            return null;
        }
    }

    boolean writeArray(JSONArray items) {
        return writeText(items == null ? "[]" : items.toString());
    }

    boolean writeObject(JSONObject items) {
        return writeText(items == null ? "{}" : items.toString());
    }

    /** @return 文件文本；不存在或读失败返回 null。 */
    private String readText() {
        if (!file.isFile()) {
            return null;
        }
        FileInputStream input = null;
        try {
            input = new FileInputStream(file);
            byte[] data = new byte[(int) file.length()];
            int offset = 0;
            while (offset < data.length) {
                int read = input.read(data, offset, data.length - offset);
                if (read < 0) {
                    break;
                }
                offset += read;
            }
            return new String(data, 0, offset, "UTF-8");
        } catch (IOException error) {
            Notice.warn(Notice.DATA, "read " + file.getName() + " failed: " + error);
            return null;
        } finally {
            close(input);
        }
    }

    private boolean writeText(String text) {
        File directory = file.getParentFile();
        if (directory != null && !directory.isDirectory() && !directory.mkdirs()) {
            Notice.warn(Notice.DATA, "cannot create " + directory);
            return false;
        }
        File temporary = new File(file.getPath() + ".part");
        FileOutputStream output = null;
        try {
            output = new FileOutputStream(temporary);
            output.write(text.getBytes("UTF-8"));
            output.flush();
            try {
                output.getFD().sync();
            } catch (IOException ignored) {
                // 有些文件系统不支持 fsync；此时 rename 仍是原子的，只是掉电可能丢最后一次写。
            }
            output.close();
            output = null;
            // rename 覆盖必须是原子操作：先 delete 再 rename 会在两步之间留下空窗。
            // File.renameTo 在 Windows 上不能覆盖已存在的文件，改用 Files.move(REPLACE_EXISTING)。
            if (!moveAtomically(temporary, file)) {
                Notice.warn(Notice.DATA, "rename " + temporary.getName() + " -> " + file.getName() + " failed");
                return false;
            }
            return true;
        } catch (IOException error) {
            Notice.warn(Notice.DATA, "write " + file.getName() + " failed: " + error);
            return false;
        } finally {
            close(output);
        }
    }

    /** 坏文件改名留底，下一次写入从干净状态开始，同时不会把损坏当成“没有数据”去覆盖。 */
    private void quarantine(Exception error) {
        File corrupt = new File(file.getPath() + ".corrupt");
        boolean moved = moveAtomically(file, corrupt);
        Notice.warn(Notice.DATA, file.getName() + " is corrupt (" + error + "), " + (moved ? "moved to " + corrupt.getName() : "rename failed"));
    }

    /** 原子替换：优先 ATOMIC_MOVE，文件系统不支持时退回 REPLACE_EXISTING（仍是一次调用）。 */
    private static boolean moveAtomically(File source, File target) {
        try {
            java.nio.file.Files.move(source.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            try {
                java.nio.file.Files.move(source.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (IOException error) {
                return false;
            }
        } catch (IOException error) {
            return false;
        }
    }

    private static void close(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }
}
