package org.telegram.messenger.voip;

import java.nio.ByteBuffer;

/** Hands a copy of the sound of a call, as it goes to the speaker, to whoever asks (live captions). scripts/calls/build.sh adds the one line of WebRTC that calls it. */
public final class PlaybackTap {
    public interface Sink {
        /** 16 bit PCM; called on the audio thread, so it must not block. */
        void samples(byte[] pcm, int sampleRate, int channels);
    }

    public static volatile Sink sink;

    public static void samples(ByteBuffer buffer, int size, int sampleRate, int channels) {
        Sink to = sink;
        if (to == null) return;
        byte[] copy = new byte[size];
        ByteBuffer view = buffer.duplicate();
        view.position(0);
        view.get(copy);
        to.samples(copy, sampleRate, channels);
    }
}
