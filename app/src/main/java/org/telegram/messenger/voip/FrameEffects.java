package org.telegram.messenger.voip;

import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

import org.webrtc.CapturerObserver;
import org.webrtc.JavaI420Buffer;
import org.webrtc.VideoFrame;
import org.webrtc.YuvHelper;

/** What the person asked of their own camera during a video call: zoom, a frozen picture, a cover in its place, a still photo. */
public final class FrameEffects {
    public interface Photo {
        /** A JPEG of the frame as it was sent, to be turned clockwise by [rotation] degrees. */
        void taken(byte[] jpeg, int rotation);
    }

    public static volatile int zoom = 1;
    public static volatile boolean frozen;
    public static volatile Photo photo;
    private static VideoFrame.Buffer cover;
    private static VideoFrame held;

    public static synchronized void reset() {
        zoom = 1;
        frozen = false;
        photo = null;
        cover(null);
        drop();
    }

    public static synchronized boolean covered() {
        return cover != null;
    }

    /** Shows [picture] in place of the camera; null gives the camera back. */
    public static synchronized void cover(Bitmap picture) {
        if (cover != null) cover.release();
        cover = null;
        if (picture == null) return;
        Bitmap scaled = Bitmap.createScaledBitmap(picture, 720, 1280, true).copy(Bitmap.Config.ARGB_8888, false);
        int w = scaled.getWidth(), h = scaled.getHeight();
        ByteBuffer rgba = ByteBuffer.allocateDirect(w * h * 4);
        scaled.copyPixelsToBuffer(rgba);
        rgba.position(0);
        JavaI420Buffer out = JavaI420Buffer.allocate(w, h);
        YuvHelper.ABGRToI420(rgba, w * 4, out.getDataY(), out.getStrideY(), out.getDataU(), out.getStrideU(), out.getDataV(), out.getStrideV(), w, h);
        cover = out;
    }

    private static void drop() {
        if (held != null) held.release();
        held = null;
    }

    static CapturerObserver wrap(final CapturerObserver to) {
        return new CapturerObserver() {
            @Override
            public void onCapturerStarted(boolean success) {
                to.onCapturerStarted(success);
            }

            @Override
            public void onCapturerStopped() {
                to.onCapturerStopped();
            }

            @Override
            public void onFrameCaptured(VideoFrame frame) {
                VideoFrame out = apply(frame);
                to.onFrameCaptured(out);
                Photo wanted = photo;
                if (wanted != null) {
                    photo = null;
                    wanted.taken(jpeg(out.getBuffer()), out.getRotation());
                }
                out.release();
            }
        };
    }

    /** A frame the caller must release. */
    private static synchronized VideoFrame apply(VideoFrame frame) {
        long at = frame.getTimestampNs();
        VideoFrame.Buffer buffer = frame.getBuffer();
        if (cover != null) {
            cover.retain();
            return new VideoFrame(cover, 0, at);
        }
        if (frozen && held != null) {
            held.getBuffer().retain();
            return new VideoFrame(held.getBuffer(), held.getRotation(), at);
        }
        if (!frozen) drop();
        int z = zoom, w = buffer.getWidth(), h = buffer.getHeight(), cw = w / z, ch = h / z;
        if (z <= 1) buffer.retain();
        else buffer = buffer.cropAndScale((w - cw) / 2, (h - ch) / 2, cw, ch, w, h);
        VideoFrame out = new VideoFrame(buffer, frame.getRotation(), at);
        if (!frozen) return out;
        // A copy of what was being sent: keeping the texture of the camera would stop the camera.
        held = new VideoFrame(buffer.toI420(), frame.getRotation(), at);
        return out;
    }

    private static byte[] jpeg(VideoFrame.Buffer buffer) {
        VideoFrame.I420Buffer i420 = buffer.toI420();
        int w = i420.getWidth(), h = i420.getHeight();
        byte[] nv21 = new byte[w * h + 2 * ((w + 1) / 2) * ((h + 1) / 2)];
        ByteBuffer y = i420.getDataY(), u = i420.getDataU(), v = i420.getDataV();
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) nv21[r * w + c] = y.get(r * i420.getStrideY() + c);
        int i = w * h;
        for (int r = 0; r < (h + 1) / 2; r++) {
            for (int c = 0; c < (w + 1) / 2; c++) {
                nv21[i++] = v.get(r * i420.getStrideV() + c);
                nv21[i++] = u.get(r * i420.getStrideU() + c);
            }
        }
        i420.release();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(new Rect(0, 0, w, h), 92, out);
        return out.toByteArray();
    }
}
