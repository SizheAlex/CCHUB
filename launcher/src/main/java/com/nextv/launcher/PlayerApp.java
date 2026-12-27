package com.nextv.launcher;

import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/** 打开独立安装的 NexTV Player。Dock 与 Player 包名不同，可以同时装在一台电视上。 */
final class PlayerApp {
    static final String PACKAGE = "com.nextv.player";
    static final String PLAY = "com.nextv.player.PLAY";
    private static final String HANDOFF = "play_handoff";

    private PlayerApp() {
    }

    /** 把片名、资料和这一条海报交给播放器。详情页自己再去找全部源。 */
    static boolean play(Context context, LauncherContent.Card card) {
        return play(context, card, -1, -1, null);
    }

    /**
     * CCHub 详情页按下播放：把集数和选好的分类（LineGroup）一起交过去，播放器只在这个分类里寻源开播；
     * group 小于 0 时由播放器先试历史源再试直连。episode 小于 0 表示只打开，不自动播放。
     */
    static boolean play(Context context, LauncherContent.Card card, int group, int episode) {
        return play(context, card, group, episode, null);
    }

    /**
     * @param line 侧栏已点选的网络源；非空时 FilmPlay 会等扫到这一条再开播，不必等全部扫完。
     */
    static boolean play(Context context, LauncherContent.Card card, int group, int episode,
            PlayHistory.Source line) {
        if (context == null || card == null || card.title == null || card.title.length() == 0) {
            return false;
        }
        JSONObject kept = new JSONObject();
        try {
            kept.put("id", card.id == null ? "" : card.id);
            kept.put("title", card.title);
            kept.put("year", card.year == null ? "" : card.year);
            kept.put("area", card.area == null ? "" : card.area);
            kept.put("director", card.director == null ? "" : card.director);
            kept.put("actor", card.actor == null ? "" : card.actor);
            kept.put("episodes", card.episodes == null ? "" : card.episodes);
            kept.put("picture", card.picture == null ? "" : card.picture);
        } catch (Exception error) {
            return false;
        }
        context.getApplicationContext().getSharedPreferences("source", Context.MODE_PRIVATE)
                .edit().putString(HANDOFF, kept.toString()).apply();
        Intent intent = new Intent(PLAY);
        intent.setClassName(PACKAGE, "com.nextv.launcher.FilmPlay");
        intent.putExtra("title", card.title);
        intent.putExtra("year", card.year == null ? "" : card.year);
        intent.putExtra("area", card.area == null ? "" : card.area);
        intent.putExtra("director", card.director == null ? "" : card.director);
        intent.putExtra("actor", card.actor == null ? "" : card.actor);
        intent.putExtra("episodes", card.episodes == null ? "" : card.episodes);
        intent.putExtra("hits", card.hits == null ? "" : card.hits);
        intent.putExtra("videoId", card.id == null ? "" : card.id);
        intent.putExtra("picture", card.picture == null ? "" : card.picture);
        if (episode >= 0) {
            intent.putExtra("autoPlay", true);
            intent.putExtra("episode", episode);
        }
        if (group >= 0) {
            intent.putExtra("sourceGroup", group);
        }
        if (line != null) {
            intent.putExtra("lineName", line.name);
            intent.putExtra("lineKey", line.sourceKey);
            intent.putExtra("lineFlag", line.flag);
            intent.putExtra("lineGroup", line.group);
            if (episode < 0) {
                intent.putExtra("autoPlay", true);
                intent.putExtra("episode", 0);
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            context.startActivity(intent);
            Notice.info(Notice.PLAY, "hand off " + card.title + " " + (card.year == null ? "" : card.year));
            return true;
        } catch (Throwable error) {
            Notice.warn(Notice.PLAY, "hand off " + error.getClass().getSimpleName());
            return false;
        }
    }

    static LauncherContent.Card handoff(Context context) {
        if (context == null) {
            return null;
        }
        String raw = context.getSharedPreferences("source", Context.MODE_PRIVATE).getString(HANDOFF, "");
        if (raw == null || raw.length() == 0) {
            return null;
        }
        try {
            JSONObject kept = new JSONObject(raw);
            String title = kept.optString("title", "");
            if (title.length() == 0) {
                return null;
            }
            return new LauncherContent.Card(title, null, false, null, true, 0, kept.optString("picture", ""),
                    kept.optString("id", title), kept.optString("year", ""),
                    kept.optString("area", ""), kept.optString("director", ""), kept.optString("actor", ""),
                    null, null, kept.optString("episodes", ""));
        } catch (Exception error) {
            return null;
        }
    }

    /**
     * 探测 VVPlay 是否已安装（能提供 KERNEL）。不再通过 OPEN 拉起桌面；
     * 应用列表入口是 Player 包内的 PlayerGate，由调用方用 {@link android.content.pm.PackageManager#getLaunchIntentForPackage} 打开。
     */
    static boolean open(Context context) {
        if (context == null) {
            return false;
        }
        if (PlayerKernel.reachable(context)) {
            return true;
        }
        try {
            context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (Throwable error) {
            return false;
        }
    }
}
