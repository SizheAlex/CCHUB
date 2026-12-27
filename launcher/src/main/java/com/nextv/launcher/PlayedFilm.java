package com.nextv.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 旧私有广播 {@code com.nextv.launcher.PLAYED} 接收端。
 * Player 已改为发行业约定 {@code com.tv.history.add}，由 {@link TvHistoryCatcher} 接收；此处仅兼容残留广播。
 */
public final class PlayedFilm extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || !PlayReport.ACTION.equals(intent.getAction())) {
            return;
        }
        String title = intent.getStringExtra("title");
        if (title == null || title.length() == 0) {
            return;
        }
        String year = intent.getStringExtra("year");
        LauncherContent.Card handed = PlayerApp.handoff(context);
        LauncherContent.Card card = handed != null && title.equals(handed.title) ? handed
                : new LauncherContent.Card(title, null, false, null, true, 0, null,
                title + "\n" + (year == null ? "" : year), year, null, null, null, null, null, null);
        int episode = intent.getIntExtra("episode", 0);
        String episodeName = intent.getStringExtra("episodeName");
        long position = intent.getLongExtra("position", 0L);
        long duration = intent.getLongExtra("duration", -1L);
        String picture = card.picture == null ? "" : card.picture;
        PlayHistory.remember(context, card, picture, episode,
                episodeName == null ? "" : episodeName, position, duration, null);
        String line = intent.getStringExtra("line");
        String sourceKey = intent.getStringExtra("sourceKey");
        if ((line != null && line.length() > 0) || (sourceKey != null && sourceKey.length() > 0)) {
            PlayHistory.rememberSource(context, card, new SourceCatalog.PlayLine(
                    line == null ? "" : line,
                    intent.getIntExtra("group", 0),
                    sourceKey == null ? "" : sourceKey,
                    intent.getStringExtra("flag"),
                    "",
                    new SourceCatalog.Episode[0]));
        }
        Notice.info(Notice.PLAY, "history home " + title + " " + (year == null ? "" : year)
                + " episode " + episode);
    }
}
