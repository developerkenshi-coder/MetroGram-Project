// SPDX-License-Identifier: GPL-3.0-or-later
// The JNI of one-to-one calls: com.metrowin.metrogram.call.NativeCall on top of tgcalls. Follows the bridge of Telegram X (app/jni/tgvoip/tgvoip.cpp, GPL-3.0).
#include <jni.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include <api/environment/environment_factory.h>
#include <rtc_base/ssl_adapter.h>
#include <rtc_base/thread.h>
#include <modules/utility/include/jvm_android.h>
#include <sdk/android/native_api/audio_device_module/audio_device_android.h>
#include <sdk/android/native_api/base/init.h>
#include <sdk/android/native_api/jni/jvm.h>
#include <sdk/android/native_api/video/wrapper.h>

#include <tgcalls/Instance.h>
#include <tgcalls/StaticThreads.h>
#include <tgcalls/VideoCaptureInterface.h>
#include <tgcalls/group/GroupInstanceCustomImpl.h>
#include <tgcalls/platform/PlatformInterface.h>
#include <tgcalls/platform/android/AndroidContext.h>
#include <tgcalls/v2/InstanceV2Impl.h>
#include <tgcalls/v2/InstanceV2ReferenceImpl.h>

namespace {

struct JRef {
  jobject obj;
  JRef(JNIEnv *env, jobject o) : obj(env->NewGlobalRef(o)) {}
  ~JRef() { webrtc::AttachCurrentThreadIfNeeded()->DeleteGlobalRef(obj); }
};

using Sink = webrtc::VideoSinkInterface<webrtc::VideoFrame>;

struct Call {
  std::unique_ptr<tgcalls::Instance> instance;
  std::shared_ptr<JRef> listener;
  std::shared_ptr<Sink> remote;
  std::string statePath;
};

struct Capture {
  std::shared_ptr<tgcalls::VideoCaptureInterface> capture;
  std::shared_ptr<Sink> preview;
};

std::string str(JNIEnv *env, jstring s) {
  if (s == nullptr) return "";
  const char *c = env->GetStringUTFChars(s, nullptr);
  std::string out(c);
  env->ReleaseStringUTFChars(s, c);
  return out;
}

std::vector<uint8_t> bytes(JNIEnv *env, jbyteArray a) {
  if (a == nullptr) return {};
  std::vector<uint8_t> out(env->GetArrayLength(a));
  env->GetByteArrayRegion(a, 0, (jsize) out.size(), reinterpret_cast<jbyte *>(out.data()));
  return out;
}

// Calls a method of the listener from a thread of tgcalls; an exception of the listener must not stay pending there.
template <typename F>
void onListener(const std::shared_ptr<JRef> &listener, const char *name, const char *sig, F call) {
  JNIEnv *env = webrtc::AttachCurrentThreadIfNeeded();
  jclass type = env->GetObjectClass(listener->obj);
  jmethodID method = env->GetMethodID(type, name, sig);
  if (method != nullptr) call(env, listener->obj, method);
  if (env->ExceptionCheck()) {
    env->ExceptionDescribe();
    env->ExceptionClear();
  }
  env->DeleteLocalRef(type);
}

bool initialized = false;

void initialize(JNIEnv *env) {
  if (initialized) return;
  JavaVM *vm = nullptr;
  env->GetJavaVM(&vm);
  webrtc::InitAndroid(vm);
  webrtc::JVM::Initialize(vm);
  webrtc::InitializeSSL();
  tgcalls::Register<tgcalls::InstanceV2Impl>();
  tgcalls::Register<tgcalls::InstanceV2ReferenceImpl>();
  initialized = true;
}

// A group call. [sources] is who owns each audio source: tgcalls asks before it plays one it does not know.
struct Sources {
  std::mutex mutex;
  std::map<uint32_t, int64_t> users;
};

struct Group {
  std::unique_ptr<tgcalls::GroupInstanceCustomImpl> instance;
  std::shared_ptr<JRef> listener;
  std::shared_ptr<Sources> sources = std::make_shared<Sources>();
  std::map<std::string, std::shared_ptr<Sink>> sinks;
};

// The answer is given at once, there is nothing to cancel.
struct Answered : tgcalls::RequestMediaChannelDescriptionTask {
  void cancel() override {}
};

// tgcalls drives the audio module of a group call as on a computer (choice of the device, mute of the microphone). WebRTC's Android module
// aborts on those instead of saying no: here they say that there is one device and no mute of its own.
struct PhoneAudio : tgcalls::DefaultWrappedAudioDeviceModule {
  using DefaultWrappedAudioDeviceModule::DefaultWrappedAudioDeviceModule;
  int16_t PlayoutDevices() override { return 0; }
  int16_t RecordingDevices() override { return 0; }
  int32_t PlayoutDeviceName(uint16_t, char *, char *) override { return -1; }
  int32_t RecordingDeviceName(uint16_t, char *, char *) override { return -1; }
  int32_t SetPlayoutDevice(uint16_t) override { return 0; }
  int32_t SetPlayoutDevice(webrtc::AudioDeviceModule::WindowsDeviceType) override { return 0; }
  int32_t SetRecordingDevice(uint16_t) override { return 0; }
  int32_t SetRecordingDevice(webrtc::AudioDeviceModule::WindowsDeviceType) override { return 0; }
  int32_t SetMicrophoneVolume(uint32_t) override { return -1; }
  int32_t MicrophoneVolume(uint32_t *) const override { return -1; }
  int32_t MaxMicrophoneVolume(uint32_t *) const override { return -1; }
  int32_t MinMicrophoneVolume(uint32_t *) const override { return -1; }
  int32_t SpeakerMuteIsAvailable(bool *available) override { *available = false; return 0; }
  int32_t SetSpeakerMute(bool) override { return -1; }
  int32_t SpeakerMute(bool *) const override { return -1; }
  int32_t MicrophoneMuteIsAvailable(bool *available) override { *available = false; return 0; }
  int32_t SetMicrophoneMute(bool) override { return -1; }
  int32_t MicrophoneMute(bool *) const override { return -1; }
};

Group *group(jlong ptr) { return reinterpret_cast<Group *>(ptr); }

// "SIM:1,2,3;FID:1,4" as written by GroupCallState.kt.
std::vector<tgcalls::MediaSsrcGroup> ssrcGroups(const std::string &text) {
  std::vector<tgcalls::MediaSsrcGroup> out;
  size_t at = 0;
  while (at < text.size()) {
    size_t end = text.find(';', at);
    if (end == std::string::npos) end = text.size();
    const size_t colon = text.find(':', at);
    if (colon != std::string::npos && colon < end) {
      tgcalls::MediaSsrcGroup g;
      g.semantics = text.substr(at, colon - at);
      for (size_t i = colon + 1; i < end;) {
        size_t comma = text.find(',', i);
        if (comma == std::string::npos || comma > end) comma = end;
        g.ssrcs.push_back((uint32_t) strtoul(text.substr(i, comma - i).c_str(), nullptr, 10));
        i = comma + 1;
      }
      out.push_back(std::move(g));
    }
    at = end + 1;
  }
  return out;
}

// The fields of CallEndpoint (Kotlin), by name.
struct Fields {
  JNIEnv *env;
  jobject obj;
  jclass type;
  Fields(JNIEnv *e, jobject o) : env(e), obj(o), type(e->GetObjectClass(o)) {}
  jlong l(const char *n) { return env->GetLongField(obj, env->GetFieldID(type, n, "J")); }
  jint i(const char *n) { return env->GetIntField(obj, env->GetFieldID(type, n, "I")); }
  bool z(const char *n) { return env->GetBooleanField(obj, env->GetFieldID(type, n, "Z")) == JNI_TRUE; }
  std::string s(const char *n) { return str(env, (jstring) env->GetObjectField(obj, env->GetFieldID(type, n, "Ljava/lang/String;"))); }
  std::vector<uint8_t> b(const char *n) { return bytes(env, (jbyteArray) env->GetObjectField(obj, env->GetFieldID(type, n, "[B"))); }
};

std::string hex(const std::vector<uint8_t> &data) {
  static const char *digits = "0123456789abcdef";
  std::string out;
  for (uint8_t b : data) {
    out.push_back(digits[b >> 4]);
    out.push_back(digits[b & 0xF]);
  }
  return out;
}

// Reflectors become endpoints and numbered TURN servers, WebRTC servers stay as they are: the rules of the official clients.
void servers(JNIEnv *env, jobjectArray list, std::vector<tgcalls::Endpoint> &endpoints, std::vector<tgcalls::RtcServer> &rtc) {
  const jsize n = env->GetArrayLength(list);
  std::vector<int64_t> reflectors;
  for (jsize i = 0; i < n; i++) {
    env->PushLocalFrame(32);
    Fields f(env, env->GetObjectArrayElement(list, i));
    if (f.z("reflector")) reflectors.push_back(f.l("id"));
    env->PopLocalFrame(nullptr);
  }
  std::sort(reflectors.begin(), reflectors.end());
  for (jsize i = 0; i < n; i++) {
    env->PushLocalFrame(32);
    Fields f(env, env->GetObjectArrayElement(list, i));
    const bool reflector = f.z("reflector");
    const std::string ipv4 = f.s("ipv4"), ipv6 = f.s("ipv6");
    const auto port = (uint16_t) f.i("port");
    const auto tag = f.b("peerTag");

    tgcalls::Endpoint endpoint;
    endpoint.endpointId = f.l("id");
    endpoint.host = tgcalls::EndpointHost{ipv4, ipv6};
    endpoint.port = port;
    endpoint.type = tgcalls::EndpointType::UdpRelay;
    if (!tag.empty() && tag.size() <= 16) memcpy(endpoint.peerTag, tag.data(), tag.size());
    endpoints.push_back(endpoint);

    tgcalls::RtcServer server;
    server.host = ipv4.empty() ? ipv6 : ipv4;
    server.port = port;
    if (reflector) {
      server.id = (uint8_t) (std::find(reflectors.begin(), reflectors.end(), endpoint.endpointId) - reflectors.begin() + 1);
      server.isTcp = f.z("tcp");
      server.login = "reflector";
      server.password = hex(tag);
      server.isTurn = true;
    } else {
      server.id = (uint8_t) endpoint.endpointId;
      server.login = f.s("username");
      server.password = f.s("password");
      server.isTurn = f.z("turn");
    }
    rtc.push_back(server);
    env->PopLocalFrame(nullptr);
  }
}

void readState(const std::string &path, tgcalls::PersistentState &state) {
  FILE *f = fopen(path.c_str(), "rb");
  if (f == nullptr) return;
  std::vector<uint8_t> data(512 * 1024);
  data.resize(fread(data.data(), 1, data.size(), f));
  fclose(f);
  state.value = std::move(data);
}

void writeState(const std::string &path, const tgcalls::PersistentState &state) {
  FILE *f = fopen(path.c_str(), "wb");
  if (f == nullptr) return;
  fwrite(state.value.data(), 1, state.value.size(), f);
  fclose(f);
}

Call *call(jlong ptr) { return reinterpret_cast<Call *>(ptr); }
Capture *cam(jlong ptr) { return reinterpret_cast<Capture *>(ptr); }

}  // namespace

#define NATIVE(type, name) extern "C" JNIEXPORT type JNICALL Java_com_metrowin_metrogram_call_NativeCall_##name

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) { return JNI_VERSION_1_6; }

NATIVE(jobjectArray, versions)(JNIEnv *env, jclass) {
  initialize(env);
  const auto versions = tgcalls::Meta::Versions();
  jobjectArray out = env->NewObjectArray((jsize) versions.size(), env->FindClass("java/lang/String"), nullptr);
  for (size_t i = 0; i < versions.size(); i++) env->SetObjectArrayElement(out, (jsize) i, env->NewStringUTF(versions[i].c_str()));
  return out;
}

NATIVE(jint, maxLayer)(JNIEnv *env, jclass) {
  initialize(env);
  return tgcalls::Meta::MaxLayer();
}

NATIVE(jlong, create)(JNIEnv *env, jclass, jstring version, jboolean outgoing, jbyteArray key, jboolean p2p, jint maxLayer, jstring customParameters, jobjectArray serverList,
                      jstring logPath, jstring statePath, jint network, jboolean micMuted, jint dataSaving, jobject listener) {
  initialize(env);
  const auto secret = bytes(env, key);
  if (secret.size() != tgcalls::EncryptionKey::kSize) return 0;
  auto keyData = std::make_shared<std::array<uint8_t, tgcalls::EncryptionKey::kSize>>();
  memcpy(keyData->data(), secret.data(), keyData->size());

  auto context = std::make_unique<Call>();
  context->listener = std::make_shared<JRef>(env, listener);
  context->statePath = str(env, statePath);
  auto l = context->listener;

  tgcalls::Config config;
  config.logPath.data = str(env, logPath);
  config.initializationTimeout = 30.0;
  config.receiveTimeout = 20.0;
  config.enableP2P = p2p == JNI_TRUE;
  config.enableVolumeControl = true;
  config.enableNS = true;
  config.enableAGC = true;
  config.enableAEC = true;
  config.maxApiLayer = maxLayer;
  config.dataSaving = static_cast<tgcalls::DataSaving>(dataSaving);
  config.customParameters = str(env, customParameters);

  tgcalls::Descriptor d{
      .version = str(env, version),
      .config = std::move(config),
      .initialNetworkType = static_cast<tgcalls::NetworkType>(network),
      .encryptionKey = tgcalls::EncryptionKey(keyData, outgoing == JNI_TRUE),
  };
  servers(env, serverList, d.endpoints, d.rtcServers);
  readState(context->statePath, d.persistentState);

  d.stateUpdated = [l](tgcalls::State state) {
    onListener(l, "onState", "(I)V", [state](JNIEnv *e, jobject o, jmethodID m) { e->CallVoidMethod(o, m, (jint) state); });
  };
  d.signalBarsUpdated = [l](int bars) {
    onListener(l, "onSignalBars", "(I)V", [bars](JNIEnv *e, jobject o, jmethodID m) { e->CallVoidMethod(o, m, (jint) bars); });
  };
  d.remoteMediaStateUpdated = [l](tgcalls::AudioState audio, tgcalls::VideoState video) {
    onListener(l, "onRemoteMedia", "(ZI)V", [audio, video](JNIEnv *e, jobject o, jmethodID m) {
      e->CallVoidMethod(o, m, (jboolean) (audio == tgcalls::AudioState::Muted), (jint) video);
    });
  };
  d.remoteBatteryLevelIsLowUpdated = [l](bool low) {
    onListener(l, "onRemoteBattery", "(Z)V", [low](JNIEnv *e, jobject o, jmethodID m) { e->CallVoidMethod(o, m, (jboolean) low); });
  };
  d.signalingDataEmitted = [l](const std::vector<uint8_t> &data) {
    onListener(l, "onSignaling", "([B)V", [&data](JNIEnv *e, jobject o, jmethodID m) {
      jbyteArray array = e->NewByteArray((jsize) data.size());
      e->SetByteArrayRegion(array, 0, (jsize) data.size(), reinterpret_cast<const jbyte *>(data.data()));
      e->CallVoidMethod(o, m, array);
      e->DeleteLocalRef(array);
    });
  };
  d.createAudioDeviceModule = [](webrtc::TaskQueueFactory *factory) {
    webrtc::EnvironmentFactory environment;
    environment.Set(factory);
    return webrtc::CreateAndroidAudioDeviceModule(environment.Create(), webrtc::AudioDeviceModule::kPlatformDefaultAudio);
  };

  context->instance = tgcalls::Meta::Create(str(env, version), std::move(d));
  if (context->instance == nullptr) return 0;
  context->instance->setMuteMicrophone(micMuted == JNI_TRUE);
  return reinterpret_cast<jlong>(context.release());
}

NATIVE(void, signaling)(JNIEnv *env, jclass, jlong ptr, jbyteArray data) { call(ptr)->instance->receiveSignalingData(bytes(env, data)); }
NATIVE(void, mute)(JNIEnv *, jclass, jlong ptr, jboolean muted) { call(ptr)->instance->setMuteMicrophone(muted == JNI_TRUE); }
NATIVE(void, network)(JNIEnv *, jclass, jlong ptr, jint type) { call(ptr)->instance->setNetworkType(static_cast<tgcalls::NetworkType>(type)); }
NATIVE(void, lowBattery)(JNIEnv *, jclass, jlong ptr, jboolean low) { call(ptr)->instance->setIsLowBatteryLevel(low == JNI_TRUE); }
NATIVE(jlong, relayId)(JNIEnv *, jclass, jlong ptr) { return call(ptr)->instance->getPreferredRelayId(); }

NATIVE(void, remoteSink)(JNIEnv *env, jclass, jlong ptr, jobject sink) {
  Call *c = call(ptr);
  c->remote = sink == nullptr ? nullptr : std::shared_ptr<Sink>(webrtc::JavaToNativeVideoSink(env, sink));
  c->instance->setIncomingVideoOutput(c->remote);
}

NATIVE(void, setCapture)(JNIEnv *, jclass, jlong ptr, jlong capture) {
  call(ptr)->instance->setVideoCapture(capture == 0 ? nullptr : cam(capture)->capture);
}

// Ends the engine; the listener hears onStopped with the debug log, after which [ptr] is gone.
NATIVE(void, stop)(JNIEnv *, jclass, jlong ptr) {
  Call *c = call(ptr);
  c->instance->stop([c](tgcalls::FinalState state) {
    writeState(c->statePath, state.persistentState);
    onListener(c->listener, "onStopped", "(Ljava/lang/String;)V", [&state](JNIEnv *e, jobject o, jmethodID m) {
      // The log may hold bytes that are not valid UTF-8 for JNI: keep what is plain ASCII.
      std::string log = state.debugLog;
      for (char &ch : log) if (ch & 0x80) ch = '?';
      jstring text = e->NewStringUTF(log.c_str());
      e->CallVoidMethod(o, m, text);
      e->DeleteLocalRef(text);
    });
    // Freed on another thread: tgcalls must not be destroyed from inside its own completion.
    webrtc::Thread *thread = tgcalls::StaticThreads::getThreads()->getWorkerThread();
    thread->PostTask([c] { delete c; });
  });
}

// [device] is "front", "back" or "screen" (the screen is captured by the Java class with the permission it was given).
NATIVE(jlong, captureCreate)(JNIEnv *env, jclass, jstring device, jboolean screen) {
  initialize(env);
  auto platform = std::make_shared<tgcalls::AndroidContext>(env, nullptr, nullptr, screen == JNI_TRUE);
  auto *c = new Capture();
  c->capture = tgcalls::VideoCaptureInterface::Create(tgcalls::StaticThreads::getThreads(), str(env, device), screen == JNI_TRUE, platform);
  return reinterpret_cast<jlong>(c);
}

NATIVE(void, captureSwitch)(JNIEnv *, jclass, jlong ptr, jboolean front) { cam(ptr)->capture->switchToDevice(front == JNI_TRUE ? "front" : "back", false); }

NATIVE(void, captureActive)(JNIEnv *, jclass, jlong ptr, jboolean active) {
  cam(ptr)->capture->setState(active == JNI_TRUE ? tgcalls::VideoState::Active : tgcalls::VideoState::Inactive);
}

NATIVE(void, captureSink)(JNIEnv *env, jclass, jlong ptr, jobject sink) {
  Capture *c = cam(ptr);
  auto next = sink == nullptr ? nullptr : std::shared_ptr<Sink>(webrtc::JavaToNativeVideoSink(env, sink));
  c->capture->setOutput(next);
  c->preview = next;
}

NATIVE(void, captureDestroy)(JNIEnv *, jclass, jlong ptr) { delete cam(ptr); }

// Group calls (tgcalls/group). [capture] is the screen for a screen sharing connection, 0 for the call itself.
NATIVE(jlong, groupCreate)(JNIEnv *env, jclass, jboolean screencast, jlong capture, jstring logPath, jobject listener) {
  initialize(env);
  auto context = std::make_unique<Group>();
  context->listener = std::make_shared<JRef>(env, listener);
  auto l = context->listener;
  auto sources = context->sources;

  tgcalls::GroupInstanceDescriptor d;
  d.threads = tgcalls::StaticThreads::getThreads();
  d.config.need_log = true;
  d.config.logPath.data = str(env, logPath);
  d.videoContentType = screencast == JNI_TRUE ? tgcalls::VideoContentType::Screencast : tgcalls::VideoContentType::Generic;
  d.disableAudioInput = screencast == JNI_TRUE;
  d.initialEnableNoiseSuppression = true;
  d.videoCodecPreferences = {tgcalls::VideoCodecName::VP8, tgcalls::VideoCodecName::VP9};
  if (capture != 0) d.videoCapture = cam(capture)->capture;
  // The sharing of the screen has no sound: without a module of its own tgcalls gives it a silent one.
  if (screencast != JNI_TRUE) d.createWrappedAudioDeviceModule = [](webrtc::TaskQueueFactory *factory) {
    webrtc::EnvironmentFactory environment;
    environment.Set(factory);
    auto module = webrtc::CreateAndroidAudioDeviceModule(environment.Create(), webrtc::AudioDeviceModule::kPlatformDefaultAudio);
    return webrtc::scoped_refptr<tgcalls::WrappedAudioDeviceModule>(webrtc::make_ref_counted<PhoneAudio>(module));
  };
  d.networkStateUpdated = [l](tgcalls::GroupNetworkState state) {
    const bool on = state.isConnected;
    onListener(l, "onConnected", "(Z)V", [on](JNIEnv *e, jobject o, jmethodID m) { e->CallVoidMethod(o, m, (jboolean) on); });
  };
  d.audioLevelsUpdated = [l](tgcalls::GroupLevelsUpdate const &update) {
    std::vector<jint> ids;
    std::vector<jfloat> levels;
    for (const auto &u : update.updates) {
      ids.push_back((jint) u.ssrc);
      levels.push_back(u.value.voice && !u.value.isMuted ? u.value.level : 0.f);
    }
    onListener(l, "onLevels", "([I[F)V", [&](JNIEnv *e, jobject o, jmethodID m) {
      jintArray i = e->NewIntArray((jsize) ids.size());
      jfloatArray f = e->NewFloatArray((jsize) levels.size());
      e->SetIntArrayRegion(i, 0, (jsize) ids.size(), ids.data());
      e->SetFloatArrayRegion(f, 0, (jsize) levels.size(), levels.data());
      e->CallVoidMethod(o, m, i, f);
      e->DeleteLocalRef(i);
      e->DeleteLocalRef(f);
    });
  };
  d.requestMediaChannelDescriptions = [sources](std::vector<uint32_t> const &ssrcs, std::function<void(std::vector<tgcalls::MediaChannelDescription> &&)> done) {
    std::vector<tgcalls::MediaChannelDescription> out;
    {
      std::lock_guard<std::mutex> lock(sources->mutex);
      for (uint32_t ssrc : ssrcs) {
        const auto it = sources->users.find(ssrc);
        if (it == sources->users.end()) continue;
        tgcalls::MediaChannelDescription c;
        c.audioSsrc = ssrc;
        c.userId = it->second;
        out.push_back(c);
      }
    }
    done(std::move(out));
    return std::make_shared<Answered>();
  };

  context->instance = std::make_unique<tgcalls::GroupInstanceCustomImpl>(std::move(d));
  return reinterpret_cast<jlong>(context.release());
}

NATIVE(void, groupPayload)(JNIEnv *, jclass, jlong ptr) {
  auto l = group(ptr)->listener;
  group(ptr)->instance->emitJoinPayload([l](tgcalls::GroupJoinPayload const &payload) {
    onListener(l, "onPayload", "(ILjava/lang/String;)V", [&payload](JNIEnv *e, jobject o, jmethodID m) {
      jstring json = e->NewStringUTF(payload.json.c_str());
      e->CallVoidMethod(o, m, (jint) payload.audioSsrc, json);
      e->DeleteLocalRef(json);
    });
  });
}

NATIVE(void, groupResponse)(JNIEnv *env, jclass, jlong ptr, jstring json) {
  group(ptr)->instance->setConnectionMode(tgcalls::GroupConnectionMode::GroupConnectionModeRtc);
  group(ptr)->instance->setJoinResponsePayload(str(env, json));
}

NATIVE(void, groupMute)(JNIEnv *, jclass, jlong ptr, jboolean muted) { group(ptr)->instance->setIsMuted(muted == JNI_TRUE); }

NATIVE(void, groupCapture)(JNIEnv *, jclass, jlong ptr, jlong capture) {
  group(ptr)->instance->setVideoCapture(capture == 0 ? nullptr : cam(capture)->capture);
}

NATIVE(void, groupSources)(JNIEnv *env, jclass, jlong ptr, jintArray ssrcs, jlongArray users) {
  const jsize n = env->GetArrayLength(ssrcs);
  std::vector<jint> ids(n);
  std::vector<jlong> who(n);
  env->GetIntArrayRegion(ssrcs, 0, n, ids.data());
  env->GetLongArrayRegion(users, 0, n, who.data());
  std::vector<uint32_t> gone;
  {
    Sources &s = *group(ptr)->sources;
    std::lock_guard<std::mutex> lock(s.mutex);
    std::map<uint32_t, int64_t> next;
    for (jsize i = 0; i < n; i++) next[(uint32_t) ids[i]] = who[i];
    for (const auto &old : s.users) if (next.count(old.first) == 0) gone.push_back(old.first);
    s.users = std::move(next);
  }
  if (!gone.empty()) group(ptr)->instance->removeSsrcs(std::move(gone));
}

// Which videos to receive: one entry of every array per video.
NATIVE(void, groupVideos)(JNIEnv *env, jclass, jlong ptr, jobjectArray endpoints, jintArray audio, jlongArray users, jobjectArray groups, jintArray quality) {
  const jsize n = env->GetArrayLength(endpoints);
  std::vector<jint> ssrcs(n), q(n);
  std::vector<jlong> who(n);
  env->GetIntArrayRegion(audio, 0, n, ssrcs.data());
  env->GetIntArrayRegion(quality, 0, n, q.data());
  env->GetLongArrayRegion(users, 0, n, who.data());
  std::vector<tgcalls::VideoChannelDescription> out;
  for (jsize i = 0; i < n; i++) {
    env->PushLocalFrame(8);
    tgcalls::VideoChannelDescription c;
    c.audioSsrc = (uint32_t) ssrcs[i];
    c.userId = who[i];
    c.endpointId = str(env, (jstring) env->GetObjectArrayElement(endpoints, i));
    c.ssrcGroups = ssrcGroups(str(env, (jstring) env->GetObjectArrayElement(groups, i)));
    c.maxQuality = static_cast<tgcalls::VideoChannelDescription::Quality>(q[i]);
    out.push_back(std::move(c));
    env->PopLocalFrame(nullptr);
  }
  group(ptr)->instance->setRequestedVideoChannels(std::move(out));
}

NATIVE(void, groupSink)(JNIEnv *env, jclass, jlong ptr, jstring endpoint, jobject sink) {
  Group *g = group(ptr);
  const std::string id = str(env, endpoint);
  if (sink == nullptr) {
    g->sinks.erase(id);
    return;
  }
  auto next = std::shared_ptr<Sink>(webrtc::JavaToNativeVideoSink(env, sink));
  g->sinks[id] = next;
  g->instance->addIncomingVideoOutput(id, next);
}

NATIVE(void, groupVolume)(JNIEnv *, jclass, jlong ptr, jint ssrc, jdouble volume) { group(ptr)->instance->setVolume((uint32_t) ssrc, volume); }

// Destroyed here, not from a thread of tgcalls: the destructor waits for them.
NATIVE(void, groupStop)(JNIEnv *, jclass, jlong ptr) {
  Group *g = group(ptr);
  g->instance->stop([] {});
  delete g;
}
