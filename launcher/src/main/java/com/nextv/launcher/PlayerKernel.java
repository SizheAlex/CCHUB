package com.nextv.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * 播放开始后才连接 NexTV Player，向它查询可播源和播放地址。
 * 搜索不走这里。
 */
final class PlayerKernel {
    private static final String ACTION = "com.nextv.player.KERNEL";
    private static final String PACKAGE = "com.nextv.player";

    private static Messenger remote;
    private static ServiceConnection connection;
    private static final ArrayList<Pending> queue = new ArrayList<Pending>();
    private static final HashMap<Integer, Reply> replies = new HashMap<Integer, Reply>();
    private static int sequence;
    private static final Messenger incoming = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message message) {
            Reply reply = replies.get(message.arg1);
            if (reply == null) {
                return;
            }
            Bundle data = message.getData();
            if (message.what == 2) {
                replies.remove(message.arg1);
                reply.onError(data == null ? "" : data.getString("error", ""));
                return;
            }
            boolean done = message.arg2 == 1;
            if (done) {
                replies.remove(message.arg1);
            }
            reply.onJson(data == null ? "" : data.getString("json", ""), done,
                    data != null && data.getBoolean("reset", false));
        }
    });

    private PlayerKernel() {
    }

    static boolean reachable(Context context) {
        if (context == null) {
            return false;
        }
        Intent intent = new Intent(ACTION);
        intent.setPackage(PACKAGE);
        return context.getPackageManager().resolveService(intent, 0) != null;
    }

    static void films(Activity activity, String keyword, final SourceCatalog.VideoListener listener) {
        Bundle bundle = base(activity, "films");
        bundle.putString("title", keyword == null ? "" : keyword);
        send(activity, bundle, new Reply() {
            @Override
            public void onJson(String json, boolean done, boolean reset) {
                if (listener != null) {
                    listener.onVideos(parseCards(json), done);
                }
            }

            @Override
            public void onError(String message) {
                if (listener != null) {
                    listener.onError(message.length() == 0 ? "这次没有搜到" : message);
                }
            }
        });
    }

    /** 点下去之前，把这一条搜索时已经拿到的线路取出来。 */
    interface ChainListener {
        void onChain(String hits);
    }

    static void carry(Activity activity, String hits, final ChainListener listener) {
        final String original = hits == null ? "" : hits;
        Bundle bundle = base(activity, "carry");
        bundle.putString("hits", original);
        send(activity, bundle, new Reply() {
            @Override
            public void onJson(String json, boolean done, boolean reset) {
                if (listener != null && done) {
                    listener.onChain(json == null || json.length() == 0 ? original : json);
                }
            }

            @Override
            public void onError(String message) {
                if (listener != null) {
                    listener.onChain(original);
                }
            }
        });
    }

    static void cancelFilms(Activity activity) {
        if (activity == null || remote == null) {
            return;
        }
        Bundle bundle = base(activity, "cancel");
        bundle.putString("what", "films");
        send(activity, bundle, null);
    }

    static void lines(Activity activity, String title, String year, final SourceCatalog.LineListener listener) {
        lines(activity, title, year, "", listener);
    }

    static void lines(Activity activity, String title, String year, String hits,
                      final SourceCatalog.LineListener listener) {
        Bundle bundle = base(activity, "lines");
        bundle.putString("title", title == null ? "" : title);
        bundle.putString("year", year == null ? "" : year);
        bundle.putString("hits", hits == null ? "" : hits);
        send(activity, bundle, new Reply() {
            private final ArrayList<SourceCatalog.PlayLine> all = new ArrayList<SourceCatalog.PlayLine>();

            @Override
            public void onJson(String json, boolean done, boolean reset) {
                if (reset) {
                    all.clear();
                }
                SourceCatalog.PlayLine[] batch = parseLines(json);
                for (int i = 0; i < batch.length; i++) {
                    if (batch[i] != null) {
                        all.add(batch[i]);
                    }
                }
                if (listener != null) {
                    listener.onLines(all.toArray(new SourceCatalog.PlayLine[all.size()]), done);
                }
            }

            @Override
            public void onError(String message) {
                if (listener != null) {
                    listener.onError(message.length() == 0 ? "没有找到可播源" : message);
                }
            }
        });
    }

    static void resolve(Activity activity, String sourceKey, String flag, String url,
                        final SourceCatalog.PlayListener listener) {
        Bundle bundle = base(activity, "resolve");
        bundle.putString("sourceKey", sourceKey == null ? "" : sourceKey);
        bundle.putString("flag", flag == null ? "" : flag);
        bundle.putString("play", url == null ? "" : url);
        send(activity, bundle, new Reply() {
            @Override
            public void onJson(String json, boolean done, boolean reset) {
                try {
                    JSONObject item = new JSONObject(json);
                    if (listener != null) {
                        listener.onPlay(item.optString("url", ""), item.optString("headers", ""));
                    }
                } catch (Exception error) {
                    if (listener != null) {
                        listener.onError("这个地址没有解析出播放链接");
                    }
                }
            }

            @Override
            public void onError(String message) {
                if (listener != null) {
                    listener.onError(message.length() == 0 ? "这个地址没有解析出播放链接" : message);
                }
            }
        });
    }

    static boolean watch(Activity activity, String url, String headers, long startMs) {
        if (activity == null || url == null || url.length() == 0) {
            return false;
        }
        Intent intent = new Intent();
        intent.setClassName(PACKAGE, "com.nextv.launcher.PlayRelay");
        intent.putExtra("url", url);
        intent.putExtra("headers", headers == null ? "" : headers);
        intent.putExtra("start", startMs);
        try {
            activity.startActivity(intent);
            return true;
        } catch (Throwable error) {
            Notice.warn(Notice.PLAYER, "open player " + error.getClass().getSimpleName());
            return false;
        }
    }

    static void cancel(Activity activity) {
        if (remote == null) {
            return;
        }
        Bundle bundle = base(activity, "cancel");
        send(activity, bundle, null);
    }

    private static Bundle base(Activity activity, String op) {
        Bundle bundle = new Bundle();
        bundle.putString("op", op);
        bundle.putString("url", activity == null ? "" : SourceConfig.url(activity));
        return bundle;
    }

    private static void send(Activity activity, Bundle bundle, Reply reply) {
        if (activity == null) {
            if (reply != null) {
                reply.onError("播放器还没有装上");
            }
            return;
        }
        int token = ++sequence;
        if (reply != null) {
            replies.put(token, reply);
        }
        Pending pending = new Pending(token, bundle);
        if (remote != null) {
            deliver(pending);
            return;
        }
        queue.add(pending);
        if (connection != null) {
            return;
        }
        connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                remote = new Messenger(service);
                ArrayList<Pending> pending = new ArrayList<Pending>(queue);
                queue.clear();
                for (int i = 0; i < pending.size(); i++) {
                    deliver(pending.get(i));
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                remote = null;
                connection = null;
            }
        };
        Intent intent = new Intent(ACTION);
        intent.setPackage(PACKAGE);
        boolean bound = false;
        try {
            bound = activity.getApplicationContext().bindService(intent, connection, Context.BIND_AUTO_CREATE);
        } catch (Throwable error) {
            Notice.warn(Notice.PLAYER, "bind player " + error.getClass().getSimpleName());
        }
        if (!bound) {
            connection = null;
            queue.clear();
            replies.remove(token);
            if (reply != null) {
                reply.onError("播放器还没有装上");
            }
        }
    }

    private static void deliver(Pending pending) {
        Message message = Message.obtain();
        message.what = 1;
        message.arg1 = pending.token;
        message.setData(pending.bundle);
        message.replyTo = incoming;
        try {
            remote.send(message);
        } catch (RemoteException error) {
            Reply reply = replies.remove(pending.token);
            if (reply != null) {
                reply.onError("播放器没有应答");
            }
        }
    }

    private static LauncherContent.Card[] parseCards(String json) {
        try {
            JSONArray array = new JSONArray(json);
            ArrayList<LauncherContent.Card> cards = new ArrayList<LauncherContent.Card>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String title = item.optString("title", "").trim();
                if (title.length() == 0) {
                    continue;
                }
                String picture = item.optString("picture", "").trim();
                String id = item.optString("id", "").trim();
                cards.add(new LauncherContent.Card(
                        title, item.optString("source", ""), false, null, true, 0,
                        picture.length() == 0 ? null : picture,
                        id.length() == 0 ? title : id,
                        item.optString("year", ""),
                        "", "", "", "", "", item.optString("episodes", ""))
                        .withHits(item.optString("hits", "")));
            }
            return cards.toArray(new LauncherContent.Card[cards.size()]);
        } catch (Exception error) {
            return new LauncherContent.Card[0];
        }
    }

    private static SourceCatalog.PlayLine[] parseLines(String json) {
        try {
            JSONArray array = new JSONArray(json);
            SourceCatalog.PlayLine[] lines = new SourceCatalog.PlayLine[array.length()];
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                JSONArray episodes = item.optJSONArray("episodes");
                int count = episodes == null ? 0 : episodes.length();
                SourceCatalog.Episode[] items = new SourceCatalog.Episode[count];
                for (int e = 0; e < count; e++) {
                    JSONObject one = episodes.optJSONObject(e);
                    if (one == null) {
                        continue;
                    }
                    items[e] = new SourceCatalog.Episode(
                            one.optString("name", ""),
                            one.optString("url", ""),
                            one.optString("sourceKey", ""),
                            one.optString("flag", ""));
                }
                lines[i] = new SourceCatalog.PlayLine(
                        item.optString("name", ""),
                        item.optInt("group", 0),
                        item.optString("sourceKey", ""),
                        item.optString("flag", ""),
                        item.optString("url", ""),
                        items);
            }
            return lines;
        } catch (Exception error) {
            return new SourceCatalog.PlayLine[0];
        }
    }

    private static Activity activityOf(View view) {
        android.content.Context context = view == null ? null : view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    static boolean watch(android.view.ViewGroup window, String url, String headers, long startMs) {
        return watch(activityOf(window), url, headers, startMs);
    }

    private interface Reply {
        void onJson(String json, boolean done, boolean reset);

        void onError(String message);
    }

    private static final class Pending {
        final int token;
        final Bundle bundle;

        Pending(int token, Bundle bundle) {
            this.token = token;
            this.bundle = bundle;
        }
    }
}
