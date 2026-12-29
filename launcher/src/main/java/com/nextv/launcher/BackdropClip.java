package com.nextv.launcher;

/** 背景面板里的一段可选视频。key 用来记住当前选中的是哪一条。 */
final class BackdropClip {
    final String key;
    final String title;
    final String cover;
    final String url;
    final String fileName;
    final long size;
    final int duration;

    BackdropClip(String key, String title, String cover, String url, String fileName,
            long size, int duration) {
        this.key = key;
        this.title = title;
        this.cover = cover;
        this.url = url;
        this.fileName = fileName;
        this.size = size;
        this.duration = duration;
    }

    static BackdropClip pixabay(PixabayVideos.Video video) {
        return new BackdropClip("pixabay:" + video.id, video.title, video.cover, video.url,
                "pixabay-" + video.id + ".mp4", video.size, video.duration);
    }
}
