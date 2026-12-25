package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.view.KeyEvent;

import java.util.List;

/**
 * Live Now Playing observer for SmartTube, YouTube Music, Spotify, and any active Android TV MediaSession.
 * Uses GuardRevival (NotificationListenerService) when granted, falling back gracefully to AudioManager.
 */
final class NowPlayingHelper {

    static final class State {
        final boolean active;
        final boolean playing;
        final String title;
        final String artist;
        final String pkg;
        final Bitmap art;

        State(boolean active, boolean playing, String title, String artist, String pkg, Bitmap art) {
            this.active = active;
            this.playing = playing;
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.pkg = pkg == null ? "" : pkg;
            this.art = art;
        }

        static final State NONE = new State(false, false, "", "", "", null);
    }

    private final Context ctx;
    private final MediaSessionManager sessions;
    private final AudioManager audio;
    private final ComponentName listener;
    private MediaController activeController;

    NowPlayingHelper(Context context) {
        this.ctx = context.getApplicationContext();
        this.sessions = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        this.audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        this.listener = new ComponentName(ctx, GuardRevival.class);
    }

    State poll() {
        activeController = null;
        if (sessions != null) {
            try {
                List<MediaController> list = sessions.getActiveSessions(listener);
                if (list != null && !list.isEmpty()) {
                    MediaController best = null;
                    for (MediaController mc : list) {
                        PlaybackState ps = mc.getPlaybackState();
                        int st = ps == null ? PlaybackState.STATE_NONE : ps.getState();
                        if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) {
                            best = mc;
                            break;
                        }
                        if (best == null && st == PlaybackState.STATE_PAUSED) best = mc;
                    }
                    if (best != null) {
                        activeController = best;
                        PlaybackState ps = best.getPlaybackState();
                        boolean playing = ps != null && (ps.getState() == PlaybackState.STATE_PLAYING
                                || ps.getState() == PlaybackState.STATE_BUFFERING);
                        MediaMetadata meta = best.getMetadata();
                        String title = "";
                        String artist = "";
                        Bitmap art = null;
                        if (meta != null) {
                            CharSequence t = meta.getText(MediaMetadata.METADATA_KEY_TITLE);
                            if (t == null) t = meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
                            if (t != null) title = t.toString().trim();
                            CharSequence a = meta.getText(MediaMetadata.METADATA_KEY_ARTIST);
                            if (a == null) a = meta.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                            if (a == null) a = meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                            if (a != null) artist = a.toString().trim();
                            art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                            if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
                            if (art == null) art = meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                        }
                        if (title.isEmpty()) title = friendlyApp(best.getPackageName());
                        if (artist.isEmpty()) artist = playing ? "NOW PLAYING" : "PAUSED";
                        return new State(true, playing, title, artist, best.getPackageName(), art);
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        if (audio != null && audio.isMusicActive()) {
            return new State(true, true, "Background Audio", "NOW PLAYING", "", null);
        }
        return State.NONE;
    }

    void togglePlayPause() {
        if (activeController != null) {
            try {
                PlaybackState ps = activeController.getPlaybackState();
                boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
                if (playing) activeController.getTransportControls().pause();
                else activeController.getTransportControls().play();
                return;
            } catch (RuntimeException ignored) {
            }
        }
        if (audio != null) {
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        }
    }

    void skipNext() {
        if (activeController != null) {
            try {
                activeController.getTransportControls().skipToNext();
                return;
            } catch (RuntimeException ignored) {
            }
        }
        if (audio != null) {
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT));
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT));
        }
    }

    void skipPrevious() {
        if (activeController != null) {
            try {
                activeController.getTransportControls().skipToPrevious();
                return;
            } catch (RuntimeException ignored) {
            }
        }
        if (audio != null) {
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS));
            audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        }
    }

    private static String friendlyApp(String pkg) {
        if (pkg == null) return "Media";
        if (pkg.contains("smarttube") || pkg.contains("teamsmart")) return "SmartTube";
        if (pkg.contains("youtube")) return "YouTube";
        if (pkg.contains("spotify")) return "Spotify";
        if (pkg.contains("netflix")) return "Netflix";
        if (pkg.contains("amazon")) return "Prime Video";
        if (pkg.contains("apple")) return "Apple TV";
        if (pkg.contains("airplay")) return "AirPlay";
        return "Audio Playing";
    }
}
