// SPDX-License-Identifier: GPL-3.0-or-later
package org.telegram.messenger.voip;

import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjection;

import org.webrtc.Camera2Enumerator;
import org.webrtc.CapturerObserver;
import org.webrtc.ContextUtils;
import org.webrtc.EglBase;
import org.webrtc.ScreenCapturerAndroid;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoCapturer;

/**
 * The camera of a video call. tgcalls creates and drives this class by this name and these signatures (platform/android): the package is the
 * one of the official app because the native code asks for it.
 */
public final class VideoCapturerDevice {
    public static volatile EglBase.Context eglContext;

    /** What Android answered when the person agreed to show the screen. */
    public static volatile Intent projection;

    private VideoCapturer capturer;
    private SurfaceTextureHelper helper;
    private long source;
    private boolean running;

    public VideoCapturerDevice(boolean screencast) {
    }

    /** A new source of tgcalls for the camera "front" or "back": at the start and at every switch. */
    public synchronized void init(long ptr, String deviceId) {
        release();
        Context context = ContextUtils.getApplicationContext();
        if ("screen".equals(deviceId)) {
            Intent permission = projection;
            if (permission == null) return;
            capturer = new ScreenCapturerAndroid(permission, new MediaProjection.Callback() { });
        } else {
            Camera2Enumerator cameras = new Camera2Enumerator(context);
            String[] names = cameras.getDeviceNames();
            if (names.length == 0) return;
            String chosen = names[0];
            for (String name : names) {
                if ("front".equals(deviceId) ? cameras.isFrontFacing(name) : cameras.isBackFacing(name)) {
                    chosen = name;
                    break;
                }
            }
            capturer = cameras.createCapturer(chosen, null);
        }
        source = ptr;
        helper = SurfaceTextureHelper.create("call-camera", eglContext);
        CapturerObserver observer = nativeGetJavaVideoCapturerObserver(ptr);
        capturer.initialize(helper, context, "screen".equals(deviceId) ? observer : FrameEffects.wrap(observer));
    }

    /** tgcalls::VideoState: 0 inactive, 1 paused, 2 active. */
    public synchronized void onStateChanged(long ptr, int state) {
        if (ptr != source || capturer == null || running == (state == 2)) return;
        running = state == 2;
        if (running) {
            capturer.startCapture(1280, 720, 30);
        } else {
            stop();
        }
    }

    public void onAspectRatioRequested(float ratio) {
    }

    public synchronized void onDestroy() {
        release();
    }

    private void stop() {
        try {
            capturer.stopCapture();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void release() {
        if (capturer != null) {
            if (running) stop();
            capturer.dispose();
            capturer = null;
        }
        if (helper != null) {
            helper.dispose();
            helper = null;
        }
        running = false;
        source = 0;
    }

    private static native CapturerObserver nativeGetJavaVideoCapturerObserver(long ptr);
}
