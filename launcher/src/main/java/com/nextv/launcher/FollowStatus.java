package com.nextv.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 追更条目的播出状态，取自豆瓣条目详情。存成短串：{@link #UPCOMING}、{@link #ENDED}、"ep:N"（更新至第 N 集）；
 * 判断不了时是空串，下次启动再查。
 */
final class FollowStatus {
    static final String UPCOMING = "upcoming";
    static final String ENDED = "ended";
    private static final String UPDATING = "ep:";
    private static final Pattern UPDATED = Pattern.compile("更新至\\s*第?\\s*(\\d+)");
    private static final Pattern WHOLE = Pattern.compile("(\\d+)\\s*集全|全\\s*(\\d+)\\s*集|已完结");
    private static final Pattern DATE = Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");
    /** 豆瓣没写更新信息的剧，首播超过这么多天就当作播完了。 */
    private static final long OLD_DAYS = 180L;

    private FollowStatus() {
    }

    static String of(JSONObject json) {
        if (json == null) {
            return "";
        }
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        String first = firstDate(json.optJSONArray("pubdate"));
        if (!json.optBoolean("is_released", true) || (first.length() > 0 && first.compareTo(today) > 0)) {
            return UPCOMING;
        }
        int total = json.optInt("episodes_count", 0);
        boolean movie = "movie".equals(json.optString("subtype", "")) || total == 0 && !json.optBoolean("is_tv", false);
        if (movie) {
            return ENDED;
        }
        int updated = -1;
        boolean whole = false;
        String[] infos = infos(json);
        for (int i = 0; i < infos.length; i++) {
            if (WHOLE.matcher(infos[i]).find()) {
                whole = true;
            }
            Matcher m = UPDATED.matcher(infos[i]);
            if (m.find()) {
                updated = Math.max(updated, Integer.parseInt(m.group(1)));
            }
        }
        if (whole || total > 0 && updated >= total) {
            return ENDED;
        }
        if (updated > 0) {
            return UPDATING + updated;
        }
        if (first.length() > 0 && daysBetween(first, today) > OLD_DAYS) {
            return ENDED;
        }
        return "";
    }

    static String label(Context context, String status) {
        if (UPCOMING.equals(status)) {
            return Text.of(context, R.string.follow_status_upcoming);
        }
        if (ENDED.equals(status)) {
            return Text.of(context, R.string.follow_status_ended);
        }
        if (status != null && status.startsWith(UPDATING)) {
            try {
                return Text.of(context, R.string.follow_status_updating,
                        Integer.parseInt(status.substring(UPDATING.length())));
            } catch (NumberFormatException ignored) {
            }
        }
        return "";
    }

    /** 豆瓣条目本身和各播放平台写的更新信息，例如「更新至5集」「24集全」。 */
    private static String[] infos(JSONObject json) {
        JSONArray vendors = json.optJSONArray("vendors");
        int n = vendors == null ? 0 : vendors.length();
        String[] out = new String[n + 1];
        out[0] = json.optString("episodes_info", "");
        for (int i = 0; i < n; i++) {
            JSONObject vendor = vendors.optJSONObject(i);
            out[i + 1] = vendor == null ? "" : vendor.optString("episodes_info", "");
        }
        return out;
    }

    private static String firstDate(JSONArray dates) {
        String first = "";
        for (int i = 0; dates != null && i < dates.length(); i++) {
            Matcher m = DATE.matcher(dates.optString(i, ""));
            if (m.find() && (first.length() == 0 || m.group(1).compareTo(first) < 0)) {
                first = m.group(1);
            }
        }
        return first;
    }

    private static long daysBetween(String from, String to) {
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            return (format.parse(to).getTime() - format.parse(from).getTime()) / 86_400_000L;
        } catch (Exception ignored) {
            return 0L;
        }
    }
}
