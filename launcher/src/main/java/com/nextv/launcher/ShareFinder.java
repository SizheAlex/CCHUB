package com.nextv.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 spider 返回的任意文本 / JSON 里找夸克分享链接、判断是否已是可播直链、描述返回值的形状。
 * 纯字符串与 JSON 逻辑，不依赖 Android、OkHttp 或 TVBox，因此放在 launcher 层，可被 JVM 单测直接跑到。
 * 网络与转存部分仍在内核侧的 QuarkDrive。
 */
final class ShareFinder {
    private static final Pattern SHARE_ID = Pattern.compile("(?i)quark\\.cn/s/([0-9A-Za-z]+)");
    private static final Pattern SHARE_URL = Pattern.compile("(?i)https?://[^\\s\"'<>]*quark\\.cn/s/[0-9A-Za-z]+[^\\s\"'<>]*");
    private static final Pattern BAIDU_SHARE = Pattern.compile("(?i)pan\\.baidu\\.com/s/[0-9A-Za-z_-]+");
    private static final Pattern PWD_KEY = Pattern.compile("(?i)\"(?:pwd_id|pwdId|shareId|share_id)\"\\s*:\\s*\"([0-9A-Za-z]{6,})\"");

    private ShareFinder() {
    }

    static boolean isQuark(SourceCatalog.PlayLine line, SourceCatalog.Episode episode) {
        if (line != null && line.group == LineGroup.QUARK) {
            return true;
        }
        String url = episode == null ? "" : episode.url;
        String flag = line != null && line.flag != null && line.flag.length() > 0
                ? line.flag : (episode == null ? "" : episode.flag);
        return shareTarget(url, flag) != null;
    }

    static String shareTarget(String url, String flag) {
        if (parseShare(url) != null) {
            return url;
        }
        if (parseShare(flag) != null) {
            return flag;
        }
        return null;
    }

    static boolean hasBaiduShare(String blob) {
        return blob != null && BAIDU_SHARE.matcher(unfold(blob)).find();
    }

    /** 从文件名、分享地址或播放器返回的文件列表里，找出要转存的夸克分享。 */
    static String pickShare(String blob, String preferredName, int index) {
        if (blob == null || blob.length() == 0) {
            return null;
        }
        LinkedHashMap<String, String> shares = new LinkedHashMap<String, String>();
        LinkedHashMap<String, String> names = new LinkedHashMap<String, String>();
        String text = unfold(blob);
        int cursor = 0;
        while (cursor < text.length()) {
            int start = text.indexOf('{', cursor);
            int array = text.indexOf('[', cursor);
            if (array >= 0 && (start < 0 || array < start)) {
                start = array;
            }
            if (start < 0) {
                break;
            }
            int end = endOfJson(text, start);
            if (end <= start) {
                cursor = start + 1;
                continue;
            }
            String piece = text.substring(start, end);
            try {
                if (piece.startsWith("{")) {
                    harvest(new JSONObject(piece), "", shares, names);
                } else {
                    harvest(new JSONArray(piece), "", shares, names);
                }
            } catch (Throwable ignored) {
            }
            cursor = end;
        }
        Matcher matcher = SHARE_URL.matcher(text);
        while (matcher.find()) {
            addShare(shares, names, matcher.group(), "");
        }
        Matcher pwd = PWD_KEY.matcher(text);
        while (pwd.find()) {
            addShare(shares, names, "https://pan.quark.cn/s/" + pwd.group(1), "");
        }
        if (shares.isEmpty()) {
            return null;
        }
        ArrayList<String> ids = new ArrayList<String>(shares.keySet());
        int chosen = 0;
        String hint = preferredName == null ? "" : preferredName.trim();
        if (hint.length() > 0) {
            for (int i = 0; i < ids.size(); i++) {
                String name = names.get(ids.get(i));
                if (name != null && name.length() > 0 && (name.contains(hint) || hint.contains(name))) {
                    chosen = i;
                    break;
                }
            }
        }
        if ((hint.length() == 0 || (chosen == 0 && ids.size() > 1)) && index >= 0 && index < ids.size()) {
            boolean named = false;
            if (hint.length() > 0) {
                String name = names.get(ids.get(chosen));
                named = name != null && name.length() > 0 && (name.contains(hint) || hint.contains(name));
            }
            if (!named) {
                chosen = index;
            }
        }
        String id = ids.get(chosen);
        String raw = shares.get(id);
        String name = names.get(id);
        if ((name == null || name.length() == 0) && hint.length() > 0) {
            name = hint;
        }
        if (name != null && name.length() > 0 && raw.indexOf('#') < 0 && raw.indexOf('|') < 0) {
            raw = raw + "#" + name;
        }
        return raw;
    }

    static String describe(String json) {
        if (json == null || json.length() == 0) {
            return "empty";
        }
        try {
            if (json.startsWith("{")) {
                JSONObject object = new JSONObject(json);
                String url = object.opt("url") == null ? "" : object.opt("url").getClass().getSimpleName();
                Object list = object.opt("list");
                String listInfo = list instanceof JSONArray ? "array" + ((JSONArray) list).length() : "none";
                String msg = object.optString("msg").replace('\n', ' ');
                if (msg.length() > 60) {
                    msg = msg.substring(0, 60);
                }
                String extra = "";
                Object raw = object.opt("url");
                if (raw instanceof String) {
                    String play = (String) raw;
                    String inner = queryParam(play, "url");
                    String type = queryParam(play, "type");
                    extra = " ulen=" + play.length()
                            + " host=" + hostOf(play)
                            + " q=" + queryKeys(play)
                            + " inner=" + hostOf(inner)
                            + " ilen=" + inner.length();
                    if (type.matches("[A-Za-z0-9_\\-]{1,16}")) {
                        extra += " type=" + type;
                    }
                }
                return "url=" + url + extra + " list=" + listInfo + " msg=" + msg;
            }
            if (json.startsWith("[")) {
                return "array " + new JSONArray(json).length();
            }
        } catch (Throwable ignored) {
        }
        return "text " + json.length();
    }

    /** 源已经拿到夸克临时下载地址，但没有给出可以转存的分享链接。 */
    static boolean directPlay(String json) {
        if (json == null || !json.startsWith("{")) {
            return false;
        }
        try {
            Object raw = new JSONObject(json).opt("url");
            if (!(raw instanceof String)) {
                return false;
            }
            String inner = queryParam((String) raw, "url");
            String host = hostOf(inner.length() == 0 ? (String) raw : inner);
            return host.contains("drive.quark.cn");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 和 Fongmi 一样，源已经给出可播放地址时直接用它。返回 [地址, 请求头 JSON]。 */
    static String[] playback(String json) {
        return stream(json, false);
    }

    /**
     * 源附带了一句提示，但地址本身已经是夸克代理或网盘下载时，仍然播放。
     * 登录网页这类地址不算。
     */
    static String[] stream(String json) {
        return stream(json, true);
    }

    private static String[] stream(String json, boolean allowNotice) {
        if (json == null || !json.startsWith("{")) {
            return null;
        }
        try {
            JSONObject object = new JSONObject(json);
            String notice = object.optString("msg").trim();
            if (notice.length() > 0 && !allowNotice) {
                return null;
            }
            String url = mediaUrl(object);
            if (!(url.startsWith("http://") || url.startsWith("https://"))) {
                return null;
            }
            if (notice.length() > 0 && !quarkStream(url)) {
                return null;
            }
            JSONObject headers = new JSONObject();
            copyHeaders(headers, object.opt("header"));
            copyHeaders(headers, object.opt("headers"));
            return new String[] {url, headers.length() == 0 ? "" : headers.toString()};
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean quarkStream(String url) {
        String inner = queryParam(url, "url");
        String host = hostOf(inner.length() == 0 ? url : inner);
        return url.contains("/proxy?") || host.contains("drive.quark.cn")
                || host.contains("127.0.0.1") || "localhost".equals(host);
    }

    private static String mediaUrl(JSONObject object) throws Exception {
        Object raw = object.opt("url");
        String url = "";
        if (raw instanceof JSONArray) {
            url = firstHttp((JSONArray) raw);
        } else if (raw != null) {
            url = String.valueOf(raw);
        }
        if (url.startsWith("[")) {
            url = firstHttp(new JSONArray(url));
        }
        String prefix = object.optString("playUrl", "");
        if (prefix.length() > 0) {
            url = prefix + url;
        }
        return url.trim();
    }

    private static String firstHttp(JSONArray array) {
        for (int i = 0; i < array.length(); i++) {
            String item = array.optString(i);
            if (item.contains("http")) {
                return item;
            }
        }
        return array.length() == 0 ? "" : array.optString(0);
    }

    private static void copyHeaders(JSONObject target, Object raw) {
        if (raw == null) {
            return;
        }
        try {
            JSONObject headers = raw instanceof JSONObject ? (JSONObject) raw
                    : raw instanceof String && ((String) raw).trim().startsWith("{")
                    ? new JSONObject(((String) raw).trim()) : null;
            if (headers == null) {
                return;
            }
            java.util.Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                target.put(key, headers.optString(key));
            }
        } catch (Throwable ignored) {
        }
    }

    static String failureMessage(String json) {
        if (json == null || !json.startsWith("{")) {
            return "";
        }
        try {
            return new JSONObject(json).optString("msg").trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static String hostOf(String url) {
        if (url == null || url.length() == 0) {
            return "";
        }
        String lower = url.toLowerCase();
        if (lower.contains("quark.cn/s/")) {
            return "quark-share";
        }
        if (lower.contains("pan.baidu.com/s/")) {
            return "baidu-share";
        }
        int scheme = lower.indexOf("://");
        if (scheme < 0) {
            return lower.startsWith("{") ? "json" : "token";
        }
        int slash = url.indexOf('/', scheme + 3);
        String host = slash < 0 ? url.substring(scheme + 3) : url.substring(scheme + 3, slash);
        int port = host.indexOf(':');
        if (port > 0) {
            host = host.substring(0, port);
        }
        return host;
    }

    static String shape(String url) {
        if (url == null || url.length() == 0) {
            return "empty";
        }
        String compact = url.trim();
        boolean charset = compact.matches("[A-Za-z0-9+/=_-]+");
        String decoded = decodeLoose(compact);
        StringBuilder out = new StringBuilder();
        out.append("mod").append(compact.length() % 4)
                .append(" set=").append(charset)
                .append(" magic=").append(magicOf(compact))
                .append(" dec=").append(decoded.length() == 0 ? "no" : kindOf(decoded))
                .append(' ');
        shapeInto(out, decoded, 0);
        String text = out.toString();
        if (text.length() > 240) {
            text = text.substring(0, 240);
        }
        return text;
    }

    private static String kindOf(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return "json";
        }
        String lower = trimmed.toLowerCase();
        if (lower.contains("quark")) {
            return "quark";
        }
        if (lower.startsWith("http")) {
            return "http";
        }
        return "text";
    }

    private static String queryParam(String url, String key) {
        int mark = url.indexOf('?');
        if (mark < 0) {
            return "";
        }
        String[] parts = url.substring(mark + 1).split("&");
        String prefix = key + "=";
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].startsWith(prefix)) {
                return urlDecode(parts[i].substring(prefix.length()));
            }
        }
        return "";
    }

    private static String queryKeys(String url) {
        int mark = url.indexOf('?');
        if (mark < 0 || mark >= url.length() - 1) {
            return "";
        }
        String[] parts = url.substring(mark + 1).split("&");
        StringBuilder keys = new StringBuilder();
        for (int i = 0; i < parts.length && i < 8; i++) {
            int eq = parts[i].indexOf('=');
            String key = eq < 0 ? parts[i] : parts[i].substring(0, eq);
            if (keys.length() > 0) {
                keys.append(',');
            }
            keys.append(key.length() > 24 ? key.substring(0, 24) : key);
        }
        return keys.toString();
    }

    private static String magicOf(String compact) {
        try {
            byte[] data = base64(compact);
            if (data == null || data.length == 0) {
                return "";
            }
            StringBuilder hex = new StringBuilder();
            int n = Math.min(4, data.length);
            for (int i = 0; i < n; i++) {
                hex.append(String.format("%02x", data[i] & 0xff));
            }
            return hex.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static byte[] inflate(byte[] data) {
        try {
            java.util.zip.GZIPInputStream in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(data));
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) >= 0 && out.size() < 200000) {
                out.write(buf, 0, n);
            }
            in.close();
            return out.toByteArray();
        } catch (Throwable ignored) {
            return data;
        }
    }

    private static String decodeLoose(String text) {
        if (text == null) {
            return "";
        }
        String compact = text.trim().replace("\n", "").replace("\r", "");
        if (compact.length() < 16 || !compact.matches("[A-Za-z0-9+/=_-]+")) {
            return "";
        }
        try {
            byte[] data = base64(compact);
            if (data == null || data.length == 0) {
                return "";
            }
            if (data.length > 2 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b) {
                data = inflate(data);
            }
            String decoded = new String(data, "UTF-8");
            int bad = 0;
            int limit = Math.min(decoded.length(), 80);
            for (int i = 0; i < limit; i++) {
                char c = decoded.charAt(i);
                if (c < 9 || (c > 13 && c < 32)) {
                    bad++;
                }
            }
            if (bad > 4) {
                return "";
            }
            return decoded;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void shapeInto(StringBuilder out, String text, int depth) {
        if (text == null || text.length() == 0 || depth > 3 || out.length() > 240) {
            return;
        }
        String trimmed = text.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            out.append(hostOf(trimmed)).append(' ');
            return;
        }
        try {
            if (trimmed.startsWith("{")) {
                JSONObject object = new JSONObject(trimmed);
                java.util.Iterator<String> keys = object.keys();
                while (keys.hasNext() && out.length() < 240) {
                    String key = keys.next();
                    Object value = object.opt(key);
                    out.append(key).append(':');
                    if (value instanceof String) {
                        String nested = decode64((String) value);
                        if (nested.length() > 0 && (nested.trim().startsWith("{") || nested.trim().startsWith("["))) {
                            out.append('{');
                            shapeInto(out, nested, depth + 1);
                            out.append('}');
                        } else if (nested.length() > 0) {
                            out.append(hostOf(nested)).append(' ');
                        } else {
                            out.append(hostOf((String) value)).append(' ');
                        }
                    } else if (value instanceof JSONObject || value instanceof JSONArray) {
                        shapeInto(out, String.valueOf(value), depth + 1);
                    } else {
                        out.append(value == null ? "null" : value.getClass().getSimpleName()).append(' ');
                    }
                }
            }
        } catch (Throwable ignored) {
            out.append("bad ");
        }
    }

    private static String unfold(String blob) {
        StringBuilder all = new StringBuilder();
        expand(all, blob, 0);
        return all.toString();
    }

    private static void expand(StringBuilder all, String blob, int depth) {
        if (blob == null || blob.length() == 0 || depth > 4) {
            return;
        }
        addPiece(all, blob);
        String decodedUrl = urlDecode(blob);
        if (!decodedUrl.equals(blob)) {
            addPiece(all, decodedUrl);
        }
        String decoded = decode64(blob);
        if (decoded.length() > 0 && all.indexOf(decoded) < 0) {
            expand(all, decoded, depth + 1);
        }
        if (blob.indexOf('\n') >= 0) {
            String[] lines = blob.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.length() > 0 && !line.equals(blob)) {
                    expand(all, line, depth + 1);
                }
            }
        }
        if (blob.indexOf('$') >= 0) {
            String[] parts = blob.split("\\$");
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].length() > 0 && !parts[i].equals(blob)) {
                    expand(all, parts[i], depth + 1);
                }
            }
        }
    }

    private static void addPiece(StringBuilder all, String piece) {
        if (piece == null || piece.length() == 0) {
            return;
        }
        if (all.length() > 0) {
            all.append('\n');
        }
        all.append(piece);
    }

    private static String urlDecode(String text) {
        if (text == null || text.indexOf('%') < 0) {
            return text == null ? "" : text;
        }
        try {
            String decoded = URLDecoder.decode(text, "UTF-8");
            if (decoded.indexOf('%') >= 0 && !decoded.equals(text)) {
                decoded = URLDecoder.decode(decoded, "UTF-8");
            }
            return decoded;
        } catch (Throwable ignored) {
            return text;
        }
    }

    private static String decode64(String text) {
        if (text == null) {
            return "";
        }
        String compact = text.trim().replace("\n", "").replace("\r", "");
        if (compact.length() < 16 || (compact.length() % 4) != 0) {
            return "";
        }
        if (!compact.matches("[A-Za-z0-9+/=_-]+")) {
            return "";
        }
        try {
            byte[] data = base64(compact);
            if (data == null || data.length == 0) {
                return "";
            }
            if (data.length > 2 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b) {
                data = inflate(data);
            }
            String decoded = new String(data, "UTF-8");
            String lower = decoded.toLowerCase();
            if (decoded.indexOf('{') < 0 && lower.indexOf("quark") < 0 && lower.indexOf("baidu") < 0
                    && decoded.indexOf("pwd") < 0 && decoded.indexOf("fid") < 0) {
                return "";
            }
            return decoded;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int endOfJson(String text, int start) {
        char open = text.charAt(start);
        char close = open == '{' ? '}' : ']';
        int depth = 0;
        boolean quote = false;
        boolean escape = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote) {
                if (escape) {
                    escape = false;
                } else if (c == '\\') {
                    escape = true;
                } else if (c == '"') {
                    quote = false;
                }
                continue;
            }
            if (c == '"') {
                quote = true;
            } else if (c == open) {
                depth += 1;
            } else if (c == close) {
                depth -= 1;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    private static void harvest(Object node, String name, LinkedHashMap<String, String> shares,
                                LinkedHashMap<String, String> names) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String label = firstText(object, "file_name", "name", "title", "format");
            if (label.length() == 0) {
                label = name;
            }
            Object urlNode = object.opt("url");
            if (urlNode instanceof String && ((String) urlNode).startsWith("[")) {
                try {
                    harvest(new JSONArray((String) urlNode), label, shares, names);
                } catch (Throwable ignored) {
                    harvest(urlNode, label, shares, names);
                }
            } else if (urlNode != null) {
                harvest(urlNode, label, shares, names);
            }
            String pwd = firstText(object, "pwd_id", "pwdId", "share_id", "shareId");
            if (pwd.length() > 0) {
                String raw = "https://pan.quark.cn/s/" + pwd;
                String pass = firstText(object, "passcode", "password");
                if (pass.length() > 0 && pass.length() <= 8) {
                    raw = raw + "|" + pass;
                }
                addShare(shares, names, raw, label);
            }
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if ("url".equals(key) || "pwd_id".equals(key)) {
                    continue;
                }
                harvest(object.opt(key), label, shares, names);
            }
            return;
        }
        if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            if (array.length() >= 2 && array.length() % 2 == 0 && array.opt(0) instanceof String) {
                boolean pairs = true;
                for (int i = 0; i < array.length(); i++) {
                    if (!(array.opt(i) instanceof String)) {
                        pairs = false;
                        break;
                    }
                }
                if (pairs) {
                    for (int i = 0; i < array.length(); i += 2) {
                        addShare(shares, names, array.optString(i + 1), array.optString(i));
                    }
                    return;
                }
            }
            for (int i = 0; i < array.length(); i++) {
                harvest(array.opt(i), name, shares, names);
            }
            return;
        }
        if (node instanceof String) {
            addShare(shares, names, (String) node, name);
        }
    }

    private static void addShare(LinkedHashMap<String, String> shares, LinkedHashMap<String, String> names,
                                 String raw, String name) {
        Share share = parseShare(raw);
        if (share == null) {
            return;
        }
        if (!shares.containsKey(share.pwdId)) {
            shares.put(share.pwdId, raw.trim());
            names.put(share.pwdId, name == null ? "" : name);
            return;
        }
        String existing = names.get(share.pwdId);
        if ((existing == null || existing.length() == 0) && name != null && name.length() > 0) {
            names.put(share.pwdId, name);
        }
    }

    private static String firstText(JSONObject object, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            String value = object.optString(keys[i]).trim();
            if (value.length() > 0 && !"null".equals(value)) {
                return value;
            }
        }
        return "";
    }

    static Share parseShare(String raw) {
        if (raw == null || raw.length() == 0) {
            return null;
        }
        String text = raw.trim();
        try {
            text = URLDecoder.decode(text, "UTF-8");
        } catch (Throwable ignored) {
        }
        String pass = "";
        String hint = "";
        int bar = text.indexOf('|');
        if (bar >= 0) {
            String extra = text.substring(bar + 1).trim();
            text = text.substring(0, bar);
            if (extra.matches("[0-9A-Za-z]{1,12}")) {
                pass = extra;
            } else {
                hint = extra;
            }
        }
        int hash = text.indexOf('#');
        if (hash >= 0) {
            if (hint.length() == 0) {
                hint = text.substring(hash + 1).trim();
            }
            text = text.substring(0, hash);
        }
        Matcher matcher = SHARE_ID.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        int query = text.indexOf('?');
        if (query >= 0) {
            pass = first(queryValue(text.substring(query + 1), "pwd"),
                    queryValue(text.substring(query + 1), "password"),
                    queryValue(text.substring(query + 1), "passcode"),
                    pass);
        }
        return new Share(matcher.group(1), pass, hint);
    }

    private static String queryValue(String query, String key) {
        String[] parts = query.split("&");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (key.equals(parts[i].substring(0, eq))) {
                return parts[i].substring(eq + 1);
            }
        }
        return "";
    }

    private static String first(String... values) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null && values[i].length() > 0) {
                return values[i];
            }
        }
        return "";
    }

    /** 先按 URL-safe 字母表解，不行再按标准字母表；都解不出来返回 null。 */
    private static byte[] base64(String compact) {
        try {
            return java.util.Base64.getUrlDecoder().decode(compact);
        } catch (IllegalArgumentException ignored) {
        }
        try {
            return java.util.Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static final class Share {
        final String pwdId;
        final String passcode;
        final String hint;

        Share(String pwdId, String passcode, String hint) {
            this.pwdId = pwdId;
            this.passcode = passcode == null ? "" : passcode;
            this.hint = hint == null ? "" : hint;
        }
    }
}
