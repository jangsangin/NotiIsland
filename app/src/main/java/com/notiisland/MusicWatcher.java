package com.notiisland;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;

import com.hchen.superlyricapi.LyricListener;
import com.hchen.superlyricapi.LyricView;
import com.hchen.superlyricapi.Receiver;
import com.hchen.superlyricapi.SuperLyric;
import com.hchen.superlyricapi.model.Line;
import com.hchen.superlyricapi.model.Lyric;
import com.hchen.superlyricapi.model.Stop;

import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 시스템 UI 안에서 재생 중인 음악(미디어 세션)과 SuperLyric 가사를 지켜본다.
 * 미디어 세션은 시스템 UI가 가진 권한으로 바로 읽고, 가사는 SuperLyricApi 수신기로 받는다.
 */
final class MusicWatcher {


    private final Context ctx;
    private final Handler main;
    private Runnable onChange;
    private MediaController active;
    private long lastPlayingAt;
    private volatile LyricView lyricView;
    private int lyricRetries;

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                lastPlayingAt = SystemClock.elapsedRealtime();
            }
            changed();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            changed();
        }

        @Override
        public void onSessionDestroyed() {
            setActive(null);
            changed();
        }
    };

    MusicWatcher(Context ctx, Handler main) {
        this.ctx = ctx;
        this.main = main;
    }

    void start(Runnable onChange) {
        this.onChange = onChange;
        try {
            MediaSessionManager msm = ctx.getSystemService(MediaSessionManager.class);
            msm.addOnActiveSessionsChangedListener(this::pick, null, main);
            pick(msm.getActiveSessions(null));
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "미디어 세션 감시 실패: " + t);
        }
        startLyrics();
    }

    private void changed() {
        if (onChange != null) onChange.run();
    }

    /** 재생 중인 세션 우선, 없으면 지금 보던 세션 유지 */
    private void pick(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
            }
            if (best == null && active != null) {
                for (MediaController c : list) {
                    if (c.getSessionToken().equals(active.getSessionToken())) {
                        best = c;
                        break;
                    }
                }
            }
        }
        setActive(best);
        changed();
    }

    private void setActive(MediaController c) {
        if (active != null && (c == null || !active.getSessionToken().equals(c.getSessionToken()))) {
            try {
                active.unregisterCallback(cb);
            } catch (Throwable ignored) {
            }
        }
        if (c != null && (active == null || !active.getSessionToken().equals(c.getSessionToken()))) {
            c.registerCallback(cb, main);
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                lastPlayingAt = SystemClock.elapsedRealtime();
            }
        }
        active = c;
    }

    // ---------- 가사 (SuperLyric) ----------

    private void startLyrics() {
        new Thread(() -> {
            try {
                Receiver.RegisterResult r = SuperLyric.receiver().register(new LyricListener() {
                    @Override
                    public void onLyric(LyricView view) {
                        lyricView = view; // 바인더 스레드: 저장만 하고 바로 반환
                    }

                    @Override
                    public void onStop(Stop stop) {
                        lyricView = null;
                    }
                });
                XposedBridge.log(HookEntry.TAG + "SuperLyric 수신 등록: " + r);
                if (r == Receiver.RegisterResult.SERVICE_UNAVAILABLE) retryLyrics();
            } catch (Throwable t) {
                XposedBridge.log(HookEntry.TAG + "SuperLyric 등록 실패: " + t);
                retryLyrics();
            }
        }, "NotiIsland-lyric").start();
    }

    private void retryLyrics() {
        if (lyricRetries++ < 20) main.postDelayed(this::startLyrics, 30_000);
    }

    // ---------- 현재 상태 ----------

    boolean wantsFastTick() {
        return active != null;
    }

    /** 지금 보여 줄 음악 정보. 보여 줄 게 없으면 null */
    Island.Music snapshot(boolean wantLyric, String lang, long lingerMs) {
        MediaController c = active;
        if (c == null) return null;
        PlaybackState st = c.getPlaybackState();
        MediaMetadata md = c.getMetadata();
        if (md == null) return null;
        long now = SystemClock.elapsedRealtime();
        boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        if (playing) lastPlayingAt = now;
        else if (now - lastPlayingAt > lingerMs) return null;

        Island.Music m = new Island.Music();
        m.title = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence artist = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (TextUtils.isEmpty(artist)) artist = md.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        m.artist = artist;
        if (TextUtils.isEmpty(m.title)) return null;
        m.art = art(md);
        m.duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st != null) {
            long pos = st.getPosition();
            if (playing && st.getLastPositionUpdateTime() > 0) {
                pos += (long) ((now - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
            }
            m.position = Math.max(0, m.duration > 0 ? Math.min(pos, m.duration) : pos);
        }
        m.playing = playing;
        m.pkg = c.getPackageName();
        m.open = c.getSessionActivity();
        m.controls = c.getTransportControls();
        m.appIcon = appIcon(m.pkg);

        if (wantLyric) fillLyric(m, lang);
        return m;
    }

    private void fillLyric(Island.Music m, String lang) {
        LyricView v = lyricView;
        if (v == null) return;
        Lyric doc = v.getLyric();
        if (doc == null) return;
        boolean samePublisher = v.getPublisher() == null || v.getPublisher().equals(m.pkg);
        boolean sameTitle = m.title != null && doc.getTitle().trim().equalsIgnoreCase(m.title.toString().trim());
        if (!samePublisher && !sameTitle) return;
        // 미디어 세션의 재생 위치로 현재 줄을 찾는다 (SuperLyric 4.x/5.x 공통)
        int idx = doc.indexAt(m.position);
        if (idx < 0) return;
        Line line = doc.getLines().get(idx);
        if (TextUtils.isEmpty(line.getText())) return;
        String tr = line.getTranslation();
        boolean hasTr = !TextUtils.isEmpty(tr);
        if ("trans".equals(lang) && hasTr) {
            m.line = tr;                       // 번역 우선
        } else {
            m.line = line.getText();
            if ("both".equals(lang) && hasTr) m.translation = tr;   // 카드에서 아래 줄로
        }
        m.hasLyric = true;
    }

    private static Bitmap art(MediaMetadata md) {
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        return b;
    }

    private android.graphics.drawable.Drawable appIcon(String pkg) {
        try {
            return ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable t) {
            return null;
        }
    }
}
