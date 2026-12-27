package com.nextv.launcher;

/**
 * 网盘（夸克）流程：授权（扫码）、把分享转存到用户网盘、取播放地址。
 * 状态全在 {@link PlaySession} 里，经 {@link PlaybackController} 拿 activity / screen / session 和监听器工厂。
 */
final class DiskFlow {
    /** 网盘线路要经本地代理再去网盘 CDN 拉流，首包比直连慢得多，给它更长的等待。 */
    static final int DISK_TIMEOUT = 30000;

    private final PlaybackController controller;

    DiskFlow(PlaybackController controller) {
        this.controller = controller;
    }

    /** 网盘授权：五处等待扫码的地方只差 onReady 要做什么，取消/失败的文案都一样。 */
    private SourceCatalog.AuthListener armed(final PlaySession s, final boolean force, final Runnable onReady,
                                             final Fail fail, final String defaultError) {
        s.diskArmed = true;
        SourceCatalog.AuthListener listener = new SourceCatalog.AuthListener() {
            @Override
            public void onReady() {
                s.diskArmed = false;
                if (controller.session() != s || (!s.open && !s.probing)) {
                    return;
                }
                onReady.run();
            }

            @Override
            public void onCancel() {
                s.diskArmed = false;
                fail.onFail(text(R.string.disk_auth_cancelled));
            }

            @Override
            public void onError(String message) {
                s.diskArmed = false;
                fail.onFail(message == null || message.length() == 0 ? defaultError : message);
            }
        };
        SourceCatalog.diskAuth(controller.activity(), controller.screen().authHost(), force, listener);
        return listener;
    }

    private interface Fail {
        void onFail(String message);
    }

    private static Fail fail(final SourceCatalog.PlayListener listener) {
        return new Fail() {
            @Override
            public void onFail(String message) {
                listener.onError(message);
            }
        };
    }

    private static Fail fail(final SourceCatalog.KeepListener listener) {
        return new Fail() {
            @Override
            public void onFail(String message) {
                listener.onError(message);
            }
        };
    }

    // ---- 网盘（夸克） ----

    /** 网盘线路：先确保已授权，再把分享转存到用户网盘并取播放地址。 */
    void openQuark(final PlaySession s, final SourceCatalog.PlayLine line, final SourceCatalog.Episode item,
                   final int episodeIndex, final SourceCatalog.PlayListener listener) {
        String share = SourceCatalog.diskShare(item == null ? "" : item.url, line == null ? "" : line.flag);
        if (share == null && line != null) {
            share = SourceCatalog.diskShare(line.url, line.name);
        }
        final String target = share;
        armed(s, false, new Runnable() {
            @Override
            public void run() {
                if (target == null) {
                    Notice.info(Notice.PLAY, "quark line has no share url");
                    listener.onError(text(R.string.disk_no_file));
                    return;
                }
                if (s.open) {
                    controller.screen().setPlayMessage(text(R.string.disk_transferring));
                }
                String hinted = target;
                if (item != null && item.name != null && item.name.length() > 0 && target.indexOf('#') < 0) {
                    hinted = target + "#" + item.name;
                }
                SourceCatalog.diskTransfer(controller.activity(), hinted, episodeIndex, controller.screen().playTitle(), listener);
            }
        }, fail(listener), text(R.string.disk_auth_failed));
    }

    private void openSaved(final PlaySession s, final String fid, final SourceCatalog.PlayListener listener) {
        armed(s, false, new Runnable() {
            @Override
            public void run() {
                if (s.open) {
                    controller.screen().setPlayMessage(text(R.string.disk_playing_saved));
                }
                SourceCatalog.diskPlaySaved(controller.activity(), fid, listener);
            }
        }, fail(listener), text(R.string.disk_auth_failed));
    }

    void startDisk(final PlaySession s, final SourceCatalog.PlayLine line, final SourceCatalog.Episode item,
                   final int episodeIndex) {
        if (s.open) {
            controller.screen().setPlayMessage(text(R.string.disk_finding));
        }
        final int token = s.nextPlayToken();
        final SourceCatalog.KeepListener kept = new SourceCatalog.KeepListener() {
            @Override
            public void onKept(String fid, String name) {
                if (controller.session() != s || !s.live(token)) {
                    return;
                }
                controller.screen().reloadSaved();
                openSaved(s, fid, controller.resolved(s, token, true, new Runnable() {
                    @Override
                    public void run() {
                        controller.screen().noteSourceFailed(true);
                    }
                }, -1L, new Runnable() {
                    @Override
                    public void run() {
                        controller.screen().noteSourceConnected();
                    }
                }));
            }

            @Override
            public void onError(String message) {
                if (controller.session() != s || !s.live(token) || shelvedQuark(message)) {
                    return;
                }
                controller.screen().noteSourceFailed(false);
                String text = diskError(message);
                controller.screen().setPlayMessage(text);
                Notice.alert(controller.activity(), text);
            }
        };
        if (line != null && line.group == LineGroup.BAIDU) {
            findDisk(s, line, item, episodeIndex, kept, 0, token);
            return;
        }
        final boolean hadCookie = SourceCatalog.diskLoggedIn(controller.activity());
        armed(s, false, new Runnable() {
            @Override
            public void run() {
                findDisk(s, line, item, episodeIndex, kept, hadCookie ? 0 : 1, token);
            }
        }, fail(kept), text(R.string.disk_not_logged_in));
    }

    private void findDisk(final PlaySession s, final SourceCatalog.PlayLine line, final SourceCatalog.Episode item,
                          final int episodeIndex, final SourceCatalog.KeepListener listener, final int attempt,
                          final int token) {
        Tasks.io("disk-find", new Runnable() {
            @Override
            public void run() {
                String sourceKey = item == null || item.sourceKey == null ? "" : item.sourceKey;
                if (SourceCatalog.diskLoggedIn(controller.activity())) {
                    SourceCatalog.diskPublish(controller.activity(), sourceKey);
                }
                final String name = item == null || item.name == null ? "" : item.name;
                DiskLocation found;
                try {
                    found = SourceCatalog.diskLocate(line, item, episodeIndex);
                } catch (Throwable error) {
                    // 内核不再吞异常；这里是子线程，不兜住会直接崩进程。
                    Notice.warn(Notice.DISK, "diskLocate threw", error);
                    found = DiskLocation.failed(text(R.string.disk_locate_error), "");
                }
                final String target = found.hasShare() ? found.share : null;
                final String playUrl = found.playUrl;
                final String playHeaders = found.playHeaders;
                final String miss = found.message;
                final String spiderMsg = found.spiderMessage;
                Tasks.main(new Runnable() {
                    @Override
                    public void run() {
                        if (controller.session() != s || (!s.open && !s.probing) || token != s.playToken) {
                            return;
                        }
                        if (target == null && playUrl.length() > 0) {
                            Notice.info(Notice.PLAY, "disk play len=" + playUrl.length());
                            playReady(s, token, item, episodeIndex, playUrl, playHeaders);
                            return;
                        }
                        boolean needsLogin = quarkAuth(spiderMsg) && !SourceCatalog.diskLoggedIn(controller.activity());
                        if (target == null && needsLogin && attempt == 0) {
                            controller.screen().setPlayMessage(text(R.string.disk_scan_first));
                            armed(s, true, new Runnable() {
                                @Override
                                public void run() {
                                    findDisk(s, line, item, episodeIndex, listener, 1, token);
                                }
                            }, fail(listener), text(R.string.disk_not_logged_in));
                            return;
                        }
                        if (target == null) {
                            listener.onError(quarkAuth(spiderMsg) ? text(R.string.disk_no_play_url) : miss);
                            return;
                        }
                        if (!SourceCatalog.diskLoggedIn(controller.activity())) {
                            armed(s, false, new Runnable() {
                                @Override
                                public void run() {
                                    keepDisk(s, target, name, episodeIndex, listener);
                                }
                            }, fail(listener), text(R.string.disk_not_logged_in));
                            return;
                        }
                        keepDisk(s, target, name, episodeIndex, listener);
                    }
                });
            }
        });
    }

    private boolean quarkAuth(String message) {
        if (message == null || message.length() == 0) {
            return false;
        }
        String lower = message.toLowerCase();
        return lower.contains("cookie") || (message.contains("夸克") && message.contains("配置"));
    }

    private void playReady(final PlaySession s, final int token, final SourceCatalog.Episode item,
                           int episodeIndex, String url, String headers) {
        if (controller.session() != s || !s.live(token)) {
            return;
        }
        controller.screen().focusPlayEpisode(episodeIndex);
        controller.screen().notePlaying(item);
        controller.screen().noteSourceConnected();
        controller.showConnecting();
        String stamped = s.applyContainer(PlaySession.lineKey(controller.screen().playSelection()), headers);
        SourceCatalog.play(controller.screen().playWindow(), url, stamped, controller.connected(s, token, true, new Runnable() {
            @Override
            public void run() {
                controller.screen().noteSourceConnected();
            }
        }), DISK_TIMEOUT, resumeAt(s));
    }

    /** 换源时接着刚才的进度。播放器还停在原片上就用实时进度，否则用切换前记下的位置。 */
    private long resumeAt(PlaySession s) {
        long live = controller.screen().playPosition();
        if (live > 0L) {
            s.sourcePosition = live;
            return live;
        }
        return s.sourcePosition;
    }

    private void keepDisk(PlaySession s, String target, String name, int episodeIndex,
                          SourceCatalog.KeepListener listener) {
        if (s.open) {
            controller.screen().setPlayMessage(text(R.string.disk_transferring));
        }
        String hinted = target;
        if (name != null && name.length() > 0 && hinted.indexOf('#') < 0 && hinted.indexOf('|') < 0) {
            hinted = hinted + "#" + name;
        }
        SourceCatalog.diskKeep(controller.activity(), hinted, episodeIndex, controller.screen().playTitle(), listener);
    }

    /** 网盘线路没播成。播放器给出了具体原因就照实显示，否则才说当前网络取不到网盘数据。 */
    void diskUnreachable(String message) {
        controller.screen().noteSourceFailed(true);
        controller.screen().clearPlaying();
        String text = message == null || message.length() == 0 || "这个地址连不上".equals(message)
                ? diskUnreachableText() : message;
        controller.screen().setPlayMessage(text);
        Notice.alert(controller.activity(), text);
        Notice.info(Notice.PLAY, "disk unreachable, fallback to direct=" + controller.screen().showDirectGroup());
    }

    /** 当前网络拦了网盘 CDN 时给用户看的提示。 */
    String diskUnreachableText() {
        return text(R.string.disk_unreachable);
    }

    private String text(int id) {
        return Text.of(controller.activity(), id);
    }

    private String text(int id, Object arg) {
        return Text.of(controller.activity(), id, arg);
    }

    private String diskError(String message) {
        if (message == null || message.length() == 0) {
            return text(R.string.disk_transfer_failed);
        }
        if (message.startsWith("未识别") || message.startsWith("转存失败") || message.startsWith("已取消")) {
            return message;
        }
        String lower = message.toLowerCase();
        if (message.contains("登录") || message.contains("授权") || lower.contains("cookie")) {
            return text(R.string.disk_transfer_failed_login);
        }
        if (message.contains("空间")) {
            return text(R.string.disk_transfer_failed_space);
        }
        if (message.contains("提取码")) {
            return text(R.string.disk_transfer_failed_code);
        }
        return text(R.string.disk_transfer_failed_with, message);
    }

    boolean shelvedQuark(String message) {
        if (!text(R.string.disk_auth_cancelled).equals(message)) {
            return false;
        }
        controller.screen().noteSourceFailed(false);
        controller.screen().setPlayMessage("");
        return true;
    }
}
