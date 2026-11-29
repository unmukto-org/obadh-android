// SPDX-License-Identifier: GPL-3.0-only
// The whole native surface of voice typing: one streaming recognizer per handle,
// over sherpa-onnx's C API. No audio capture, no files written, no network.
// A handle is used from one thread at a time (VoiceRecognitionPipeline's worker).
#include <jni.h>

#include <string>

#include "sherpa-onnx/c-api/c-api.h"

namespace {

struct Recognizer {
  const SherpaOnnxOnlineRecognizer *recognizer = nullptr;
  const SherpaOnnxOnlineStream *stream = nullptr;
};

std::string Utf8(JNIEnv *env, jstring value) {
  const char *chars = env->GetStringUTFChars(value, nullptr);
  std::string result(chars ? chars : "");
  if (chars) env->ReleaseStringUTFChars(value, chars);
  return result;
}

Recognizer *From(jlong handle) { return reinterpret_cast<Recognizer *>(handle); }

}  // namespace

extern "C" {

// Returns 0 when the model cannot be loaded. Paths are plain ASCII app-private files.
JNIEXPORT jlong JNICALL Java_org_unmukto_obadh_voice_SherpaNative_create(
    JNIEnv *env, jclass, jstring encoder, jstring decoder, jstring joiner,
    jstring tokens, jint threads, jfloat trailing_silence) {
  const std::string encoder_path = Utf8(env, encoder);
  const std::string decoder_path = Utf8(env, decoder);
  const std::string joiner_path = Utf8(env, joiner);
  const std::string tokens_path = Utf8(env, tokens);

  SherpaOnnxOnlineRecognizerConfig config = {};
  config.feat_config.sample_rate = 16000;
  config.feat_config.feature_dim = 80;
  config.model_config.transducer.encoder = encoder_path.c_str();
  config.model_config.transducer.decoder = decoder_path.c_str();
  config.model_config.transducer.joiner = joiner_path.c_str();
  config.model_config.tokens = tokens_path.c_str();
  config.model_config.num_threads = threads;
  config.model_config.provider = "cpu";
  config.model_config.model_type = "zipformer2";
  config.model_config.debug = 0;
  // Greedy search, as on iOS and macOS: it never revises a word already shown.
  config.decoding_method = "greedy_search";
  config.max_active_paths = 4;
  config.enable_endpoint = 1;
  config.rule1_min_trailing_silence = 2.4f;
  config.rule2_min_trailing_silence = trailing_silence;
  config.rule3_min_utterance_length = 25;

  auto *owner = new Recognizer();
  owner->recognizer = SherpaOnnxCreateOnlineRecognizer(&config);
  if (!owner->recognizer) {
    delete owner;
    return 0;
  }
  owner->stream = SherpaOnnxCreateOnlineStream(owner->recognizer);
  if (!owner->stream) {
    SherpaOnnxDestroyOnlineRecognizer(owner->recognizer);
    delete owner;
    return 0;
  }
  return reinterpret_cast<jlong>(owner);
}

// Feeds 16 kHz mono samples and decodes whatever is ready.
JNIEXPORT void JNICALL Java_org_unmukto_obadh_voice_SherpaNative_accept(
    JNIEnv *env, jclass, jlong handle, jfloatArray samples, jint count) {
  Recognizer *owner = From(handle);
  if (!owner || count <= 0 || count > env->GetArrayLength(samples)) return;
  jfloat *data = env->GetFloatArrayElements(samples, nullptr);
  if (!data) return;
  SherpaOnnxOnlineStreamAcceptWaveform(owner->stream, 16000, data, count);
  env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
  while (SherpaOnnxIsOnlineStreamReady(owner->recognizer, owner->stream) == 1) {
    SherpaOnnxDecodeOnlineStream(owner->recognizer, owner->stream);
  }
}

// UTF-8 bytes, not a jstring: JNI strings are modified UTF-8.
JNIEXPORT jbyteArray JNICALL Java_org_unmukto_obadh_voice_SherpaNative_text(
    JNIEnv *env, jclass, jlong handle) {
  Recognizer *owner = From(handle);
  std::string text;
  if (owner) {
    const SherpaOnnxOnlineRecognizerResult *result =
        SherpaOnnxGetOnlineStreamResult(owner->recognizer, owner->stream);
    if (result) {
      if (result->text) text = result->text;
      SherpaOnnxDestroyOnlineRecognizerResult(result);
    }
  }
  jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
  if (bytes && !text.empty()) {
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()),
                            reinterpret_cast<const jbyte *>(text.data()));
  }
  return bytes;
}

JNIEXPORT jboolean JNICALL Java_org_unmukto_obadh_voice_SherpaNative_isEndpoint(
    JNIEnv *, jclass, jlong handle) {
  Recognizer *owner = From(handle);
  return owner && SherpaOnnxOnlineStreamIsEndpoint(owner->recognizer, owner->stream) == 1
             ? JNI_TRUE
             : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_org_unmukto_obadh_voice_SherpaNative_reset(
    JNIEnv *, jclass, jlong handle) {
  Recognizer *owner = From(handle);
  if (owner) SherpaOnnxOnlineStreamReset(owner->recognizer, owner->stream);
}

JNIEXPORT void JNICALL Java_org_unmukto_obadh_voice_SherpaNative_destroy(
    JNIEnv *, jclass, jlong handle) {
  Recognizer *owner = From(handle);
  if (!owner) return;
  SherpaOnnxDestroyOnlineStream(owner->stream);
  SherpaOnnxDestroyOnlineRecognizer(owner->recognizer);
  delete owner;
}

}  // extern "C"
