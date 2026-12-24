package com.gathin.tvhome;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.SystemClock;

/**
 * Procedural spatial UI sound synthesizer (zero external audio assets):
 * - Tactile glass tick (16ms damped crystalline harmonic tap on focus glide).
 * - Aperture launch resonance (120ms warm sub-bass swell when launching an app).
 */
final class SpatialAudioFx {

    private static final int SAMPLE_RATE = 44100;
    private final short[] tickPcm;
    private final short[] launchPcm;
    private long lastTickMs;

    SpatialAudioFx() {
        tickPcm = synthGlassTick();
        launchPcm = synthApertureSwell();
    }

    void playGlassTick() {
        long now = SystemClock.uptimeMillis();
        if (now - lastTickMs < 48L) return;
        lastTickMs = now;
        playOnce(tickPcm);
    }

    void playApertureLaunch() {
        playOnce(launchPcm);
    }

    private static short[] synthGlassTick() {
        int samples = (int) (SAMPLE_RATE * 0.018f);
        short[] buf = new short[samples];
        for (int i = 0; i < samples; i++) {
            double t = i / (double) SAMPLE_RATE;
            double env = Math.sin(Math.min(1.0, i / 18.0) * Math.PI * 0.5) * Math.exp(-t * 210.0);
            double wave = 0.65 * Math.sin(2.0 * Math.PI * 1480.0 * t)
                    + 0.35 * Math.sin(2.0 * Math.PI * 2960.0 * t);
            buf[i] = (short) (wave * env * 32767.0 * 0.14);
        }
        return buf;
    }

    private static short[] synthApertureSwell() {
        int samples = (int) (SAMPLE_RATE * 0.13f);
        short[] buf = new short[samples];
        double phase = 0.0;
        for (int i = 0; i < samples; i++) {
            double frac = i / (double) samples;
            double freq = 76.0 - 34.0 * frac;
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double env = Math.sin(Math.min(1.0, frac * 6.0) * Math.PI * 0.5) * Math.pow(1.0 - frac, 1.5);
            double wave = Math.sin(phase) + 0.18 * Math.sin(phase * 3.0);
            buf[i] = (short) (wave * env * 32767.0 * 0.24);
        }
        return buf;
    }

    private static void playOnce(short[] pcm) {
        try {
            int bytes = pcm.length * 2;
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bytes)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(pcm, 0, pcm.length);
            track.setNotificationMarkerPosition(pcm.length);
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                @Override public void onMarkerReached(AudioTrack t) {
                    try { t.release(); } catch (RuntimeException ignored) {}
                }
                @Override public void onPeriodicNotification(AudioTrack t) {}
            });
            track.play();
        } catch (RuntimeException ignored) {
        }
    }
}
