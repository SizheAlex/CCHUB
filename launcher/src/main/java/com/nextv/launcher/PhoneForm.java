package com.nextv.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;

/**
 * 给手机用的添加订阅页。只在订阅列表打开时监听。
 * 提交地址后先返回识别结果，手机确认后才回调保存。回调在接收线程上。
 */
final class PhoneForm {
    static final int PORT = 8787;

    static final class Review {
        final String kind;
        final String signature;
        final String next;
        final boolean landscape;
        /** 当前这一屏之外还能再加载。 */
        final boolean more;
        final String[] titles;

        Review(String kind, String signature, String next, boolean landscape, boolean more, String[] titles) {
            this.kind = kind == null ? "" : kind;
            this.signature = signature == null ? "" : signature;
            this.next = next == null ? "" : next;
            this.landscape = landscape;
            this.more = more;
            this.titles = titles == null ? new String[0] : titles;
        }
    }

    interface Session {
        Review review(String name, String url, int screens);

        void confirm(String name, String url, String kind, String signature, String next, boolean landscape, int screens);
    }

    interface SourceSink {
        void save(String url);
    }

    private static final class Pending {
        final String token;
        final String name;
        final String url;
        final String kind;
        final String signature;
        final String next;
        final boolean landscape;
        final int screens;

        Pending(String token, String name, String url, String kind, String signature, String next, boolean landscape,
                int screens) {
            this.token = token;
            this.name = name;
            this.url = url;
            this.kind = kind;
            this.signature = signature;
            this.next = next;
            this.landscape = landscape;
            this.screens = screens;
        }
    }

    private final Session session;
    private final java.security.SecureRandom random = new java.security.SecureRandom();
    private ServerSocket socket;
    private volatile boolean running;
    private volatile Pending pending;
    private volatile SourceSink sourceSink;

    PhoneForm(Session session) {
        this.session = session;
    }

    void setSourceSink(SourceSink sink) {
        sourceSink = sink;
        pending = null;
    }

    boolean start() {
        stop();
        try {
            ServerSocket server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT));
            socket = server;
            running = true;
            Thread thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "subscription-form");
            thread.setDaemon(true);
            thread.start();
            return true;
        } catch (IOException error) {
            stop();
            return false;
        }
    }

    void stop() {
        running = false;
        ServerSocket server = socket;
        socket = null;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
        }
    }

    static String field(String body, String key) {
        if (body == null || key == null) {
            return "";
        }
        String[] parts = body.split("&");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) {
                continue;
            }
            if (key.equals(decode(parts[i].substring(0, eq)))) {
                return decode(parts[i].substring(eq + 1));
            }
        }
        return "";
    }

    static String decode(String raw) {
        try {
            return URLDecoder.decode(raw, "UTF-8").trim();
        } catch (Exception error) {
            return "";
        }
    }

    static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** saved 为 true 时是提交成功页；name 为空字符串时是缺字段的提示。 */
    static String page(boolean saved, String name) {
        String body;
        if (saved) {
            body = "<p class=\"note\">已添加到电视：「" + escape(name) + "」</p>"
                    + "<p><a href=\"/\">继续添加</a></p>";
        } else if (name != null) {
            body = "<p class=\"note\">请填写名称和地址</p>" + form();
        } else {
            body = form();
        }
        return shell(body);
    }

    static String sourcePage(boolean saved) {
        String body;
        if (saved) {
            body = "<p class=\"note\">已保存到电视</p><p><a href=\"/\">再改一次</a></p>";
        } else {
            body = "<form method=\"post\" action=\"/\">"
                    + "<label>播放源地址</label>"
                    + "<input name=\"url\" required placeholder=\"https://\" autofocus>"
                    + "<button type=\"submit\">保存到电视</button></form>";
        }
        return shell("播放源", body);
    }

    private static String form() {
        return "<form method=\"post\" action=\"/\">"
                + "<label>订阅名称</label><input name=\"name\" required autofocus>"
                + "<label>订阅地址</label>"
                + "<input name=\"url\" required placeholder=\"https://movie.douban.com/people/用户ID/wish\">"
                + "<button type=\"submit\">识别这个地址</button></form>";
    }

    /** 识别结果页。titles 为空时只提示没有影片。 */
    static String preview(String token, String name, String[] titles) {
        return preview(token, name, titles, false, 0);
    }

    /** more 为真时让用户填再加载几屏。screens 是这次已经多取的屏数。 */
    static String preview(String token, String name, String[] titles, boolean more, int screens) {
        if (titles == null || titles.length == 0) {
            return shell("<p class=\"note\">没有从「" + escape(name) + "」识别到影片</p>"
                    + "<p><a href=\"/\">重新填写</a></p>");
        }
        int chosen = screens < 0 ? 0 : Math.min(screens, 8);
        StringBuilder list = new StringBuilder();
        list.append("<p class=\"note\">识别到 ").append(titles.length).append(" 部，确认后保存到电视</p><ol>");
        int shown = Math.min(titles.length, 40);
        for (int i = 0; i < shown; i++) {
            list.append("<li>").append(escape(titles[i])).append("</li>");
        }
        if (titles.length > shown) {
            list.append("<li>…</li>");
        }
        list.append("</ol><form method=\"post\" action=\"/confirm\">");
        list.append("<input type=\"hidden\" name=\"token\" value=\"").append(escape(token)).append("\">");
        if (more) {
            list.append("<label>这一页还能再加载。要加几屏？填 0 就只要这一屏</label>");
            list.append("<input name=\"screens\" type=\"number\" min=\"0\" max=\"8\" value=\"").append(chosen).append("\">");
            list.append("<button type=\"submit\" name=\"again\" value=\"1\">按这个屏数再识别</button>");
        } else {
            list.append("<input type=\"hidden\" name=\"screens\" value=\"").append(chosen).append("\">");
        }
        list.append("<button type=\"submit\">确认并保存</button></form>");
        list.append("<p><a href=\"/\">重新填写</a></p>");
        return shell(list.toString());
    }

    private static String shell(String body) {
        return shell("添加订阅", body);
    }

    private static String shell(String title, String body) {
        return "<!DOCTYPE html><html lang=\"zh\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + escape(title) + "</title><style>"
                + "body{margin:0;background:#3d7eb4;font-family:sans-serif;color:#fff}"
                + "main{max-width:440px;margin:28px auto;padding:0 20px 40px}"
                + "h1{font-weight:500;font-size:28px}"
                + "label{display:block;margin:18px 0 8px}"
                + "ol{padding-left:22px}li{margin:8px 0}"
                + "input,button,a{font-size:18px}"
                + "input{width:100%;box-sizing:border-box;padding:14px 16px;border:0;border-radius:14px;color:#111}"
                + "button,a{display:block;margin-top:22px;text-align:center;text-decoration:none;"
                + "background:#e6edf3;color:#111;border:0;border-radius:14px;padding:14px}"
                + "</style></head><body><main><h1>" + escape(title) + "</h1>" + body + "</main></body></html>";
    }

    private void loop() {
        while (running) {
            ServerSocket server = socket;
            if (server == null) {
                return;
            }
            try {
                Socket client = server.accept();
                handle(client);
            } catch (IOException error) {
                if (!running) {
                    return;
                }
            }
        }
    }

    private void handle(Socket client) {
        try {
            client.setSoTimeout(4000);
            InputStream in = client.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int one = 0;
            int two = 0;
            int three = 0;
            while (head.size() < 8192) {
                int value = in.read();
                if (value < 0) {
                    break;
                }
                head.write(value);
                if (three == '\r' && two == '\n' && one == '\r' && value == '\n') {
                    break;
                }
                three = two;
                two = one;
                one = value;
            }
            String header = head.toString("ISO-8859-1");
            int split = header.indexOf("\r\n\r\n");
            String top = split >= 0 ? header.substring(0, split) : header;
            int lineEnd = top.indexOf("\r\n");
            String request = lineEnd >= 0 ? top.substring(0, lineEnd) : top;
            int length = contentLength(top);
            byte[] body = new byte[Math.min(Math.max(length, 0), 16384)];
            int got = 0;
            while (got < body.length) {
                int count = in.read(body, got, body.length - got);
                if (count < 0) {
                    break;
                }
                got += count;
            }
            String text = new String(body, 0, got, "UTF-8");
            String path = path(request);
            SourceSink sink = sourceSink;
            if (sink != null) {
                if (request.startsWith("POST ")) {
                    String url = field(text, "url");
                    if (url.length() == 0) {
                        write(client, 400, sourcePage(false));
                    } else {
                        sink.save(url);
                        write(client, 200, sourcePage(true));
                    }
                } else if (request.startsWith("GET ")) {
                    write(client, 200, sourcePage(false));
                } else {
                    write(client, 404, sourcePage(false));
                }
                return;
            }
            if (request.startsWith("POST ") && "/confirm".equals(path)) {
                if ("1".equals(field(text, "again"))) {
                    again(client, text);
                } else {
                    confirm(client, text);
                }
            } else if (request.startsWith("POST ")) {
                review(client, text);
            } else if (request.startsWith("GET ")) {
                write(client, 200, page(false, null));
            } else {
                write(client, 404, page(false, null));
            }
        } catch (IOException ignored) {
        } finally {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void review(Socket client, String text) throws IOException {
        SubscriptionBook.Item item = SubscriptionBook.item(field(text, "name"), field(text, "url"));
        if (item == null) {
            write(client, 400, page(false, ""));
            return;
        }
        Review found;
        try {
            found = session.review(item.name, item.url, 0);
        } catch (RuntimeException error) {
            found = new Review("", "", "", false, false, new String[0]);
        }
        if (found == null || found.titles.length == 0) {
            pending = null;
            write(client, 200, preview("", item.name, new String[0]));
            return;
        }
        String token = token();
        pending = new Pending(token, item.name, item.url, found.kind, found.signature, found.next, found.landscape, 0);
        write(client, 200, preview(token, item.name, found.titles, found.more, 0));
    }

    private void again(Socket client, String text) throws IOException {
        Pending current = pending;
        String token = field(text, "token");
        if (current == null || token.length() == 0 || !current.token.equals(token)) {
            write(client, 400, shell("<p class=\"note\">这次识别已经失效，请重新填写</p><p><a href=\"/\">重新填写</a></p>"));
            return;
        }
        int screens = screens(text);
        Review found;
        try {
            found = session.review(current.name, current.url, screens);
        } catch (RuntimeException error) {
            found = new Review("", "", "", false, false, new String[0]);
        }
        if (found == null || found.titles.length == 0) {
            write(client, 200, preview(token, current.name, new String[0]));
            return;
        }
        pending = new Pending(token, current.name, current.url, found.kind, found.signature, found.next,
                found.landscape, screens);
        write(client, 200, preview(token, current.name, found.titles, found.more, screens));
    }

    private void confirm(Socket client, String text) throws IOException {
        Pending current = pending;
        String token = field(text, "token");
        if (current == null || token.length() == 0 || !current.token.equals(token)) {
            write(client, 400, shell("<p class=\"note\">这次识别已经失效，请重新填写</p><p><a href=\"/\">重新填写</a></p>"));
            return;
        }
        pending = null;
        int screens = text.indexOf("screens=") >= 0 ? screens(text) : current.screens;
        session.confirm(current.name, current.url, current.kind, current.signature, current.next, current.landscape, screens);
        write(client, 200, page(true, current.name));
    }

    private static int screens(String text) {
        try {
            int value = Integer.parseInt(field(text, "screens"));
            if (value < 0) {
                return 0;
            }
            return Math.min(value, 8);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static String path(String request) {
        String[] parts = request.split(" ");
        if (parts.length < 2) {
            return "/";
        }
        String value = parts[1];
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        return value;
    }

    private String token() {
        byte[] bytes = new byte[8];
        random.nextBytes(bytes);
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xff;
            if (value < 16) {
                hex.append('0');
            }
            hex.append(Integer.toHexString(value));
        }
        return hex.toString();
    }

    private static int contentLength(String header) {
        String[] lines = header.split("\r\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].length() >= 15 && lines[i].substring(0, 15).equalsIgnoreCase("Content-Length:")) {
                try {
                    return Integer.parseInt(lines[i].substring(15).trim());
                } catch (NumberFormatException error) {
                    return 0;
                }
            }
        }
        return 0;
    }

    private static void write(Socket client, int status, String html) throws IOException {
        byte[] bytes = html.getBytes("UTF-8");
        String reason = status == 200 ? "OK" : status == 400 ? "Bad Request" : "Not Found";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        OutputStream out = client.getOutputStream();
        out.write(head.getBytes("ISO-8859-1"));
        out.write(bytes);
        out.flush();
    }
}
