package com.nextv.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public class JsonFileTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File target() {
        return new File(folder.getRoot(), "data/index.json");
    }

    @Test
    public void writeArrayThenReadBack() throws Exception {
        JSONArray items = new JSONArray();
        items.put(new JSONObject().put("id", "a").put("n", 1));
        items.put("plain");
        JsonFile file = new JsonFile(target());
        assertTrue(file.writeArray(items));
        assertTrue(file.exists());
        JSONArray back = file.readArray();
        assertNotNull(back);
        // Android 自带的 org.json 没有 similar()；逐项比较。
        assertEquals(items.length(), back.length());
        assertEquals("a", back.getJSONObject(0).getString("id"));
        assertEquals(1, back.getJSONObject(0).getInt("n"));
        assertEquals("plain", back.getString(1));
    }

    @Test
    public void writeObjectThenReadBack() throws Exception {
        JSONObject object = new JSONObject().put("title", "片名").put("year", 2024).put("ok", true);
        JsonFile file = new JsonFile(target());
        assertTrue(file.writeObject(object));
        JSONObject back = file.readObject();
        assertNotNull(back);
        assertEquals("片名", back.optString("title"));
        assertEquals(2024, back.optInt("year"));
        assertTrue(back.optBoolean("ok"));
        assertEquals(object.length(), back.length());
    }

    @Test
    public void missingFileReadsAsEmpty() {
        JsonFile file = new JsonFile(target());
        assertFalse(file.exists());
        JSONArray array = file.readArray();
        assertNotNull(array);
        assertEquals(0, array.length());
        JSONObject object = file.readObject();
        assertNotNull(object);
        assertEquals(0, object.length());
    }

    @Test
    public void corruptFileIsQuarantined() throws Exception {
        File path = target();
        path.getParentFile().mkdirs();
        FileOutputStream out = new FileOutputStream(path);
        out.write("[{\"id\": \"a\", ".getBytes(StandardCharsets.UTF_8));
        out.close();
        JsonFile file = new JsonFile(path);
        assertNull(file.readArray());
        assertFalse(path.exists());
        File corrupt = new File(path.getPath() + ".corrupt");
        assertTrue(corrupt.isFile());
        // 隔离之后再读，等于没有文件：返回空数组而不是 null。
        JSONArray afterwards = file.readArray();
        assertNotNull(afterwards);
        assertEquals(0, afterwards.length());
    }

    @Test
    public void corruptObjectFileIsQuarantined() throws Exception {
        File path = target();
        path.getParentFile().mkdirs();
        FileOutputStream out = new FileOutputStream(path);
        out.write("{\"title\": ".getBytes(StandardCharsets.UTF_8));
        out.close();
        assertNull(new JsonFile(path).readObject());
        assertFalse(path.exists());
        assertTrue(new File(path.getPath() + ".corrupt").isFile());
    }

    @Test
    public void writeLeavesNoPartFile() throws Exception {
        File path = target();
        JsonFile file = new JsonFile(path);
        assertTrue(file.writeArray(new JSONArray().put(1)));
        assertTrue(file.writeArray(new JSONArray().put(2)));
        String[] names = path.getParentFile().list();
        assertNotNull(names);
        for (String name : names) {
            assertFalse(name, name.endsWith(".part"));
        }
        assertEquals(1, names.length);
        assertEquals("[2]", file.readArray().toString());
    }

    @Test
    public void nullPayloadWritesEmptyContainer() {
        JsonFile file = new JsonFile(target());
        assertTrue(file.writeArray(null));
        assertEquals(0, file.readArray().length());
        assertTrue(file.writeObject(null));
        assertEquals(0, file.readObject().length());
    }
}
