package com.nextv.launcher;

import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

import java.security.MessageDigest;

/**
 * Player → 桌面行业约定历史/收藏广播（对齐 TCL 系 {@code com.tv.history.*} / {@code com.tv.favorite.*}）。
 * 仅在 {@code com.nextv.player} 进程发送；Dock 由 {@link TvHistoryCatcher} 按 {@code packageName} 分流接收。
 */
final class PlayReport {
    static final String PACKAGE = "com.nextv.player";
    static final String ACTION_PLAY = "com.nextv.player.PLAY";
    static final String ACTION_HISTORY_ADD = "com.tv.history.add";
    static final String ACTION_HISTORY_DEL = "com.tv.history.del.tolauncher";
    static final String ACTION_FAVORITE_ADD = "com.tv.favorite.add";
    static final String ACTION_FAVORITE_DEL = "com.tv.favorite.del.tolauncher";
    /** @deprecated 旧私有广播；新路径不再发送。 */
    static final String ACTION = "com.nextv.launcher.PLAYED";

    private PlayReport() {
    }

    static boolean isPlayerProcess(Context context) {
        return context != null && PACKAGE.equals(context.getPackageName());
    }

    /** 出画后 / 进度心跳：新增或更新历史。 */
    static void send(Context context, LauncherContent.Card card, SourceCatalog.PlayLine line, PlayScreen screen) {
        send(context, card, line, screen, landscapeOf(screen, card));
    }

    static void send(Context context, LauncherContent.Card card, SourceCatalog.PlayLine line, PlayScreen screen,
                     String landscapeUrl) {
        if (!isPlayerProcess(context) || card == null) {
            return;
        }
        Intent intent = base(ACTION_HISTORY_ADD, card, line, screen, landscapeUrl);
        context.sendBroadcast(intent);
        Notice.info(Notice.PLAY, "history add " + intent.getStringExtra("videoName")
                + " id=" + intent.getStringExtra("videoId"));
    }

    /** 删除一条历史（Player 侧有入口时调用）。 */
    static void removeHistory(Context context, LauncherContent.Card card) {
        if (!isPlayerProcess(context) || card == null) {
            return;
        }
        Intent intent = new Intent(ACTION_HISTORY_DEL);
        putIdentity(intent, card);
        context.sendBroadcast(intent);
        Notice.info(Notice.PLAY, "history del id=" + videoId(card));
    }

    /** 收藏 / 追更。 */
    static void favorite(Context context, LauncherContent.Card card, SourceCatalog.PlayLine line,
                         PlayScreen screen, String landscapeUrl) {
        if (!isPlayerProcess(context) || card == null) {
            return;
        }
        Intent intent = base(ACTION_FAVORITE_ADD, card, line, screen, landscapeUrl);
        context.sendBroadcast(intent);
        Notice.info(Notice.PLAY, "favorite add " + intent.getStringExtra("videoName"));
    }

    static void unfavorite(Context context, LauncherContent.Card card) {
        if (!isPlayerProcess(context) || card == null) {
            return;
        }
        Intent intent = new Intent(ACTION_FAVORITE_DEL);
        putIdentity(intent, card);
        context.sendBroadcast(intent);
        Notice.info(Notice.PLAY, "favorite del id=" + videoId(card));
    }

    private static Intent base(String action, LauncherContent.Card card, SourceCatalog.PlayLine line,
                               PlayScreen screen, String landscapeUrl) {
        Intent intent = new Intent(action);
        putIdentity(intent, card);
        String title = card.title == null ? "" : card.title;
        intent.putExtra("videoName", title);
        intent.putExtra("currentPosition", positionOf(screen));
        intent.putExtra("duration", durationOf(screen));
        int episode = episodeIndex(screen);
        String episodeName = episodeName(screen);
        String episodeId = episode >= 0 ? String.valueOf(episode) : "";
        intent.putExtra("episodeName", episodeName);
        intent.putExtra("updateInfo", episodeName);
        intent.putExtra("episodeId", episodeId);
        String portrait = card.picture == null ? "" : card.picture;
        String landscape = landscapeUrl == null ? "" : landscapeUrl.trim();
        intent.putExtra("videoImgUrl", portrait);
        intent.putExtra("horizontalImgUrl", landscape);
        intent.putExtra("viewTime", System.currentTimeMillis());
        intent.putExtra("startUpMode", "activity");
        intent.putExtra("cmdstring", "cmdInfo");
        intent.putExtra("cmdInfo", cmdInfo(card, episodeId, episodeName, positionOf(screen)));
        if (line != null) {
            intent.putExtra("group", line.group);
            intent.putExtra("line", line.name == null ? "" : line.name);
            intent.putExtra("flag", line.flag == null ? "" : line.flag);
            intent.putExtra("sourceKey", line.sourceKey == null ? "" : line.sourceKey);
        }
        return intent;
    }

    private static void putIdentity(Intent intent, LauncherContent.Card card) {
        String id = videoId(card);
        intent.putExtra("videoId", id);
        intent.putExtra("showId", id);
        intent.putExtra("programId", id);
        intent.putExtra("packageName", PACKAGE);
        intent.putExtra("package_name", PACKAGE);
        intent.putExtra("srcApp", ACTION_PLAY);
        intent.putExtra("srcapp", ACTION_PLAY);
    }

    static String videoId(LauncherContent.Card card) {
        if (card == null) {
            return "";
        }
        String id = card.id == null ? "" : card.id.trim();
        if (id.startsWith("nextv:")) {
            id = id.substring("nextv:".length());
        }
        if (id.length() > 0) {
            return id;
        }
        String title = card.title == null ? "" : card.title.trim();
        String year = card.year == null ? "" : card.year.trim();
        return hash(title + "\n" + year);
    }

    private static String cmdInfo(LauncherContent.Card card, String episodeId, String episodeName, long position) {
        JSONObject json = new JSONObject();
        try {
            json.put("videoId", videoId(card));
            json.put("title", card.title == null ? "" : card.title);
            json.put("year", card.year == null ? "" : card.year);
            json.put("hits", card.hits == null ? "" : card.hits);
            json.put("episodeId", episodeId == null ? "" : episodeId);
            json.put("episodeName", episodeName == null ? "" : episodeName);
            json.put("position", position);
            if (card.picture != null && card.picture.length() > 0) {
                json.put("picture", card.picture);
            }
        } catch (Exception ignored) {
        }
        return json.toString();
    }

    private static String landscapeOf(PlayScreen screen, LauncherContent.Card card) {
        if (screen == null || card == null || card.id == null) {
            return "";
        }
        String shown = screen.landscapeCover(card.id);
        return shown == null ? "" : shown;
    }

    private static long positionOf(PlayScreen screen) {
        return screen == null ? 0L : screen.playPosition();
    }

    private static long durationOf(PlayScreen screen) {
        if (screen == null || screen.playWindow() == null) {
            return -1L;
        }
        return SourceCatalog.duration(screen.playWindow());
    }

    private static int episodeIndex(PlayScreen screen) {
        if (screen == null) {
            return 0;
        }
        int episode = screen.playingEpisodeIndex();
        return episode < 0 ? 0 : episode;
    }

    private static String episodeName(PlayScreen screen) {
        if (screen == null) {
            return "";
        }
        String name = screen.playingEpisodeName();
        return name == null ? "" : name;
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes("UTF-8"));
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (int i = 0; i < digest.length; i++) {
                builder.append(String.format("%02x", digest[i] & 0xff));
            }
            return builder.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
