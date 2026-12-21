package org.telegram.messenger.voip;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * The sound of a call on its way to the speaker and from the microphone: a louder voice for who speaks softly, who is talking, and a copy for live
 * captions. scripts/calls/build.sh adds the two lines of WebRTC that call it.
 */
public final class PlaybackTap {
    public interface Sink {
        /** 16 bit PCM; called on the audio thread, so it must not block. */
        void samples(byte[] pcm, int sampleRate, int channels);
    }

    public static volatile Sink sink;
    /** How much louder the other side is played (1 as it comes). */
    public static volatile float gain = 1f;
    public static volatile boolean muted;
    /** Buffers of 10 ms with a voice in them, mine (only while not muted) and theirs. */
    public static volatile int mine, theirs;
    /** When the microphone last heard a voice, muted or not (System.currentTimeMillis). */
    public static volatile long heard;

    public static void reset() {
        gain = 1f;
        muted = false;
        mine = 0;
        theirs = 0;
        heard = 0;
    }

    public static void samples(ByteBuffer buffer, int size, int sampleRate, int channels) {
        ShortBuffer pcm = shorts(buffer, size);
        if (loud(pcm)) theirs++;
        float g = gain;
        if (g != 1f) {
            for (int i = 0; i < pcm.limit(); i++) pcm.put(i, (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, (int) (pcm.get(i) * g))));
        }
        Sink to = sink;
        if (to == null) return;
        byte[] copy = new byte[size];
        ByteBuffer view = buffer.duplicate();
        view.position(0);
        view.get(copy);
        to.samples(copy, sampleRate, channels);
    }

    public static void recorded(ByteBuffer buffer, int size) {
        if (!loud(shorts(buffer, size))) return;
        heard = System.currentTimeMillis();
        if (!muted) mine++;
    }

    private static ShortBuffer shorts(ByteBuffer buffer, int size) {
        ByteBuffer view = buffer.duplicate();
        view.position(0);
        view.limit(size);
        return view.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
    }

    private static boolean loud(ShortBuffer pcm) {
        long sum = 0;
        int n = 0;
        for (int i = 0; i < pcm.limit(); i += 8, n++) sum += Math.abs(pcm.get(i));
        return n > 0 && sum / n > 700;
    }
}
