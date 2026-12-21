// SPDX-License-Identifier: GPL-3.0-or-later
// The JNI of one-to-one calls: com.metrowin.metrogram.call.NativeCall on top of tgcalls. Follows the bridge of Telegram X (app/jni/tgvoip/tgvoip.cpp, GPL-3.0).
#include <jni.h>

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <memory>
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
