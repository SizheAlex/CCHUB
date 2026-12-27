package com.nextv.launcher;

/**
 * {@link Kernel#diskLocate} 的结果。三种情况互斥：
 * <ul>
 *   <li>{@link #share} 非空 —— 需要先转存，再调 diskKeep；</li>
 *   <li>{@link #playUrl} 非空 —— 源已经给了直链，直接播；</li>
 *   <li>都为空 —— {@link #message} 是给用户看的失败原因。</li>
 * </ul>
 * {@link #spiderMessage} 是源自己返回的原始错误，launcher 用它判断"源还没登录夸克"。
 */
final class DiskLocation {
    final String share;
    final String playUrl;
    final String playHeaders;
    final String message;
    final String spiderMessage;

    private DiskLocation(String share, String playUrl, String playHeaders, String message, String spiderMessage) {
        this.share = share == null ? "" : share;
        this.playUrl = playUrl == null ? "" : playUrl;
        this.playHeaders = playHeaders == null ? "" : playHeaders;
        this.message = message == null ? "" : message;
        this.spiderMessage = spiderMessage == null ? "" : spiderMessage;
    }

    static DiskLocation toKeep(String share, String spiderMessage) {
        return new DiskLocation(share, "", "", "", spiderMessage);
    }

    static DiskLocation toPlay(String playUrl, String playHeaders, String spiderMessage) {
        return new DiskLocation("", playUrl, playHeaders, "", spiderMessage);
    }

    static DiskLocation failed(String message, String spiderMessage) {
        return new DiskLocation("", "", "", message, spiderMessage);
    }

    boolean hasShare() {
        return share.length() > 0;
    }

    boolean hasPlayUrl() {
        return playUrl.length() > 0;
    }
}
