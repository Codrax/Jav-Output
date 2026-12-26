#!/bin/sh
# Downloads what Jav-Output needs (not committed): sherpa-onnx 1.13.8 (the last release with espeak-ng; 2.x speaks
# only words in its lexicon) for the PC and Android, and the Kokoro int8 multi-lang v1.0 voice model (126 MB).
set -e
cd "$(dirname "$0")/.."
R=https://github.com/k2-fsa/sherpa-onnx/releases/download
V=1.13.8
mkdir -p libs models
for f in sherpa-onnx-jvm-$V.jar sherpa-onnx-native-lib-linux-x64-$V.jar sherpa-onnx-$V.aar; do
    [ -f libs/$f ] || curl -fL -o libs/$f $R/v$V/$f
done
# Android: the AAR's classes and JNI libraries. Its onnxruntime (1.28.2) is renamed libonnxruntime_sherpa.so: voice
# activation ships libonnxruntime.so 1.32, and ORT versions its symbols (OrtGetApiBase@VERS_1.28.2), so one copy
# can't serve both. patchelf points sherpa's libraries at the renamed copy.
rm -rf libs/android && mkdir -p libs/android && (cd libs/android && unzip -q ../sherpa-onnx-$V.aar classes.jar 'jni/arm64-v8a/*' 'jni/x86_64/*')
for d in libs/android/jni/*; do
    mv $d/libonnxruntime.so $d/libonnxruntime_sherpa.so
    patchelf --set-soname libonnxruntime_sherpa.so $d/libonnxruntime_sherpa.so
    for l in $d/libsherpa-onnx-*.so; do patchelf --replace-needed libonnxruntime.so libonnxruntime_sherpa.so $l; done
done
if [ ! -d models/kokoro-int8-multi-lang-v1_0 ]; then
    curl -fL $R/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2 | tar xj -C models
fi
echo done
