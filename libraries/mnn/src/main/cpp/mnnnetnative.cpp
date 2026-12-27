//
//  mnnnetnative.cpp
//  MNN
//
//  Created by MNN on 2019/01/29.
//  Copyright © 2018, Alibaba Group Holding Limited
//

#include <android/bitmap.h>
#include <jni.h>
#include <string.h>
#include <MNN/ImageProcess.hpp>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>
#include <climits>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_mnn_MNNNetNative_nativeCreateNetFromFile(JNIEnv *env, jclass type, jstring modelName_) {
    const char *modelName = env->GetStringUTFChars(modelName_, 0);
    auto interpreter      = MNN::Interpreter::createFromFile(modelName);
    env->ReleaseStringUTFChars(modelName_, modelName);

    return (jlong)interpreter;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_mnn_MNNNetNative_nativeCreateNetFromBuffer(JNIEnv *env, jclass type, jbyteArray jbuffer) {
    if (nullptr == jbuffer) {
        return 0;
    }

    auto length = env->GetArrayLength(jbuffer);
    auto destBuffer = env->GetByteArrayElements(jbuffer, nullptr);
    auto interpreter      = MNN::Interpreter::createFromBuffer(destBuffer, length);
    env->ReleaseByteArrayElements(jbuffer, destBuffer, 0);

    return (jlong)interpreter;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeReleaseNet(JNIEnv *env, jclass type,
                                                                                             jlong netPtr) {
    if (0 == netPtr) {
        return 0;
    }
    delete ((MNN::Interpreter *)netPtr);
    return 0;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeCreateSession(
    JNIEnv *env, jclass type, jlong netPtr, jint forwardType, jint numThread, jobjectArray jsaveTensors,
    jobjectArray joutputTensors) {
    MNN::ScheduleConfig config;
    config.type = (MNNForwardType)forwardType;
    if (numThread > 0) {
        config.numThread = numThread;
    }

    if (jsaveTensors != NULL) {
        int size = env->GetArrayLength(jsaveTensors);
        std::vector<std::string> saveNamesVector;

        for (int i = 0; i < size; i++) {
            jstring jname       = (jstring)env->GetObjectArrayElement(jsaveTensors, i);
            const char *name    = env->GetStringUTFChars(jname, NULL);
            std::string nameStr = name;
            saveNamesVector.push_back(nameStr);

            env->ReleaseStringUTFChars(jname, name);
        }
        config.saveTensors = saveNamesVector;
    }

    if (joutputTensors != NULL) {
        int size = env->GetArrayLength(joutputTensors);
        std::vector<std::string> saveNamesVector;

        for (int i = 0; i < size; i++) {
            jstring jname       = (jstring)env->GetObjectArrayElement(joutputTensors, i);
            const char *name    = env->GetStringUTFChars(jname, NULL);
            std::string nameStr = name;
            saveNamesVector.push_back(nameStr);

            env->ReleaseStringUTFChars(jname, name);
        }

        config.path.outputs = saveNamesVector;
    }

    auto session = ((MNN::Interpreter *)netPtr)->createSession(config);
    return (jlong)session;
}

extern "C" JNIEXPORT void JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeReleaseSession(JNIEnv *env,
                                                                                                jclass type,
                                                                                                jlong netPtr,
                                                                                                jlong sessionPtr) {
    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;
    net->releaseSession(session);
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeRunSession(JNIEnv *env, jclass type,
                                                                                            jlong netPtr,
                                                                                            jlong sessionPtr) {
    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;
    return net->runSession(session);
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeRunSessionWithCallback(
    JNIEnv *env, jclass type, jlong netPtr, jlong sessionPtr, jobjectArray nameArray, jlongArray jtensoraddrs) {
    int nameSize   = env->GetArrayLength(nameArray);
    int tensorSize = env->GetArrayLength(jtensoraddrs);
    if (tensorSize < nameSize) {
        MNN_ERROR("tensor array not enough!");
    }

    jlong *tensoraddrs = (jlong *)env->GetLongArrayElements(jtensoraddrs, nullptr);

    std::vector<std::string> nameVector;

    for (int i = 0; i < nameSize; i++) {
        jstring jname       = (jstring)env->GetObjectArrayElement(nameArray, i);
        const char *name    = env->GetStringUTFChars(jname, NULL);
        std::string nameStr = name;
        nameVector.push_back(nameStr);

        env->ReleaseStringUTFChars(jname, name);
        env->DeleteLocalRef(jname);
    }

    MNN::TensorCallBack beforeCallBack = [&](const std::vector<MNN::Tensor *> &ntensors, const std::string &opName) {
        return true;
    };

    MNN::TensorCallBack AfterCallBack = [&](const std::vector<MNN::Tensor *> &ntensors, const std::string &opName) {
        for (int i = 0; i < nameVector.size(); i++) {
            if (nameVector.at(i) == opName) {
                auto ntensor = ntensors[0];

                auto outputTensorUser = new MNN::Tensor(ntensor, MNN::Tensor::TENSORFLOW);
                ntensor->copyToHostTensor(outputTensorUser);
                tensoraddrs[i] = (long)outputTensorUser;
            }
        }
        return true;
    };

    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;

    net->runSessionWithCallBack(session, beforeCallBack, AfterCallBack, true);

    env->SetLongArrayRegion(jtensoraddrs, 0, tensorSize, tensoraddrs);

    env->ReleaseLongArrayElements(jtensoraddrs, tensoraddrs, 0);

    return 0;
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeReshapeSession(JNIEnv *env,
                                                                                                jclass type,
                                                                                                jlong netPtr,
                                                                                                jlong sessionPtr) {
    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;
    net->resizeSession(session);
    int status = -1;
    return net->getSessionInfo(session, MNN::Interpreter::RESIZE_STATUS, &status) ? status : -1;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeGetSessionInput(
    JNIEnv *env, jclass type, jlong netPtr, jlong sessionPtr, jstring name_) {
    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;
    if (nullptr == name_) {
        return (jlong)net->getSessionInput(session, nullptr);
    }

    const char *name = env->GetStringUTFChars(name_, 0);
    auto tensor      = net->getSessionInput(session, name);

    env->ReleaseStringUTFChars(name_, name);
    return (jlong)tensor;
}

extern "C" JNIEXPORT jlong JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeGetSessionOutput(
    JNIEnv *env, jclass type, jlong netPtr, jlong sessionPtr, jstring name_) {
    auto net     = (MNN::Interpreter *)netPtr;
    auto session = (MNN::Session *)sessionPtr;
    if (nullptr == name_) {
        return (jlong)net->getSessionOutput(session, nullptr);
    }
    const char *name = env->GetStringUTFChars(name_, 0);
    auto tensor      = net->getSessionOutput(session, name);
    env->ReleaseStringUTFChars(name_, name);
    return (jlong)tensor;
}

namespace {
void tensorError(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    auto error = env->FindClass("java/lang/IllegalArgumentException");
    if (error != nullptr) env->ThrowNew(error, message);
}

// JNI exposes contiguous arrays. Reject unknown layouts or shapes whose byte
// counts overflow MNN's signed int tensor API before calling elementSize().
int checkedElements(MNN::Tensor* tensor, halide_type_t expected) {
    if (!tensor) return 0;
    const auto type = tensor->getType();
    if (type.code != expected.code || type.bits != expected.bits || type.lanes != 1) return 0;
    const auto layout = tensor->getDimensionType();
    const bool packed = layout == MNN::Tensor::CAFFE_C4;
    if (!packed && layout != MNN::Tensor::CAFFE && layout != MNN::Tensor::TENSORFLOW) return 0;
    const auto& buffer = tensor->buffer();
    if (buffer.dimensions < 0 || buffer.dimensions > 8 || (packed && buffer.dimensions < 2)) return 0;
    int count = 1;
    for (int i = buffer.dimensions - 1; i >= 0; --i) {
        int extent = tensor->length(i);
        if (extent <= 0 || (extent > 1 && buffer.dim[i].stride != count)) return 0;
        if (packed && i == 1) {
            if (extent > INT_MAX - 3) return 0;
            extent = (extent + 3) & ~3;
        }
        if (count > INT_MAX / (type.bits / 8) / extent) return 0;
        count *= extent;
    }
    return tensor->elementSize() == count ? count : 0;
}

template <typename T, typename Array, typename ReadRegion>
void setInput(JNIEnv* env, jlong net, jlong handle, Array data, ReadRegion read) {
    try {
        if (!net || !data) return tensorError(env, "Missing network or input array");
        auto* tensor = reinterpret_cast<MNN::Tensor*>(handle);
        const int count = checkedElements(tensor, halide_type_of<T>());
        if (!count || env->GetArrayLength(data) != count || env->ExceptionCheck()) {
            return tensorError(env, "Expected a complete tensor with matching data type and layout");
        }
        auto* target = tensor->host<T>();
        if (!target || tensor->buffer().device != 0) return tensorError(env, "Input tensor is not host-mapped");
        std::vector<T> input(count);
        (env->*read)(data, 0, count, input.data());
        if (env->ExceptionCheck()) return;
        memcpy(target, input.data(), input.size() * sizeof(T));
    } catch (...) {
        tensorError(env, "Could not write input tensor");
    }
}

template <typename T, typename JavaType, typename Array, typename WriteRegion>
jint readTensor(JNIEnv* env, jlong handle, Array dest, WriteRegion write) {
    try {
        auto* tensor = reinterpret_cast<MNN::Tensor*>(handle);
        const int count = checkedElements(tensor, halide_type_of<T>());
        if (!dest) return count;
        if (!count || env->GetArrayLength(dest) < count || env->ExceptionCheck()) return JNI_FALSE;

        std::unique_ptr<MNN::Tensor> host;
        if (!tensor->host<T>() || tensor->buffer().device != 0) {
            host = std::make_unique<MNN::Tensor>(tensor, tensor->getDimensionType(), true);
            if (checkedElements(host.get(), halide_type_of<T>()) != count ||
                !host->host<T>() || !tensor->copyToHostTensor(host.get())) return JNI_FALSE;
            tensor = host.get();
        }
        const auto* source = tensor->host<T>();
        if (!source) return JNI_FALSE;
        (env->*write)(dest, 0, count, reinterpret_cast<const JavaType*>(source));
        return env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}
} // namespace

extern "C" JNIEXPORT void JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeReshapeTensor(
    JNIEnv* env, jclass, jlong netPtr, jlong tensorPtr, jintArray dims_) {
    try {
        auto* tensor = reinterpret_cast<MNN::Tensor*>(tensorPtr);
        if (!netPtr || !tensor || !dims_) return tensorError(env, "Missing tensor or shape");
        const int rank = env->GetArrayLength(dims_);
        if (env->ExceptionCheck()) return;
        const bool packed = tensor->getDimensionType() == MNN::Tensor::CAFFE_C4;
        if (rank > 8 || (packed && rank < 2)) return tensorError(env, "Invalid tensor rank");
        std::vector<int> dims(rank);
        if (rank) env->GetIntArrayRegion(dims_, 0, rank, dims.data());
        if (env->ExceptionCheck()) return;
        const auto type = tensor->getType();
        int bytes = type.bytes();
        for (int i = 0; i < rank; ++i) {
            int extent = dims[i];
            if (extent <= 0 || bytes <= 0) return tensorError(env, "Invalid tensor extent");
            if (packed && i == 1) {
                if (extent > INT_MAX - 3) return tensorError(env, "Tensor channels overflow");
                extent = (extent + 3) & ~3;
            }
            if (bytes > INT_MAX / extent) return tensorError(env, "Tensor size overflow");
            bytes *= extent;
        }
        reinterpret_cast<MNN::Interpreter*>(netPtr)->resizeTensor(tensor, dims);
    } catch (...) {
        tensorError(env, "Could not reshape tensor");
    }
}

extern "C" JNIEXPORT void JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeSetInputIntData(
    JNIEnv* env, jclass, jlong netPtr, jlong tensorPtr, jintArray data_) {
    setInput<int>(env, netPtr, tensorPtr, data_, &JNIEnv::GetIntArrayRegion);
}

extern "C" JNIEXPORT void JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeSetInputFloatData(
    JNIEnv* env, jclass, jlong netPtr, jlong tensorPtr, jfloatArray data_) {
    setInput<float>(env, netPtr, tensorPtr, data_, &JNIEnv::GetFloatArrayRegion);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_ai_assistance_mnn_MNNNetNative_nativeTensorGetDimensions(JNIEnv* env, jclass, jlong tensorPtr) {
    auto* tensor = reinterpret_cast<MNN::Tensor*>(tensorPtr);
    if (!tensor || tensor->buffer().dimensions < 0 || tensor->buffer().dimensions > 8) {
        tensorError(env, "Invalid tensor dimensions");
        return nullptr;
    }
    const int rank = tensor->buffer().dimensions;
    jint dims[8];
    for (int i = 0; i < rank; ++i) dims[i] = tensor->length(i);
    auto result = env->NewIntArray(rank);
    if (result && rank) env->SetIntArrayRegion(result, 0, rank, dims);
    return env->ExceptionCheck() ? nullptr : result;
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeTensorGetUINT8Data(
    JNIEnv* env, jclass, jlong tensorPtr, jbyteArray dest) {
    return readTensor<uint8_t, jbyte>(env, tensorPtr, dest, &JNIEnv::SetByteArrayRegion);
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeTensorGetIntData(
    JNIEnv* env, jclass, jlong tensorPtr, jintArray dest) {
    return readTensor<int, jint>(env, tensorPtr, dest, &JNIEnv::SetIntArrayRegion);
}

extern "C" JNIEXPORT jint JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeTensorGetData(
    JNIEnv* env, jclass, jlong tensorPtr, jfloatArray dest) {
    return readTensor<float, jfloat>(env, tensorPtr, dest, &JNIEnv::SetFloatArrayRegion);
}

namespace {
int imageChannels(int format) {
    switch (format) {
        case MNN::CV::RGBA:
        case MNN::CV::BGRA: return 4;
        case MNN::CV::RGB:
        case MNN::CV::BGR: return 3;
        case MNN::CV::GRAY: return 1;
        default: return 0;
    }
}

// Buffer input has no stride argument. Only tightly packed planes are valid.
// Bitmap input uses the actual byte stride reported by Android.
int checkedImageLayout(int width, int height, int format, int stride, int capacity) {
    if (width <= 0 || height <= 0 || stride < 0 || capacity <= 0) return 0;
    if (format == 10 || format == 11) { // MNNImageProcess.Format.YUV_420 / YUV_NV21
        if (stride || (width & 1) || (height & 1)) return 0;
        const int64_t plane = static_cast<int64_t>(width) * height;
        return plane + plane / 2 <= capacity ? width : 0;
    }
    const int channels = imageChannels(format);
    if (!channels || width > INT_MAX / channels) return 0;
    const int row = width * channels;
    if (!stride) stride = row;
    return stride >= row && stride <= capacity / height ? stride : 0;
}

bool readFloats(JNIEnv* env, jfloatArray values, float* target, int count) {
    if (!values || env->GetArrayLength(values) < count || env->ExceptionCheck()) return false;
    env->GetFloatArrayRegion(values, 0, count, target);
    if (env->ExceptionCheck()) return false;
    for (int i = 0; i < count; ++i) if (!std::isfinite(target[i])) return false;
    return true;
}

struct ImageTarget {
    MNN::Tensor* tensor;
    int bytes = 0;
    std::unique_ptr<MNN::CV::ImageProcess> process;

    bool prepare(JNIEnv* env, int source, int dest, int filter, int wrap,
                 jfloatArray matrix, jfloatArray mean, jfloatArray normal) {
        const int channels = imageChannels(dest);
        if (!tensor || !channels || filter < 0 || filter > 2 || wrap < 0 || wrap > 2 ||
            tensor->buffer().dimensions != 4 || tensor->length(0) != 1 ||
            tensor->length(tensor->getDimensionType() == MNN::Tensor::TENSORFLOW ? 3 : 1) != channels) {
            return false;
        }
        const int floats = checkedElements(tensor, halide_type_of<float>());
        bytes = floats ? floats * sizeof(float) : checkedElements(tensor, halide_type_of<uint8_t>());
        if (!bytes || !tensor->host<uint8_t>() || tensor->buffer().device != 0) return false;

        MNN::CV::ImageProcess::Config config;
        float values[9];
        if (!readFloats(env, matrix, values, 9) || !readFloats(env, mean, config.mean, 3) ||
            !readFloats(env, normal, config.normal, 3)) return false;
        config.sourceFormat = static_cast<MNN::CV::ImageFormat>(source);
        config.destFormat = static_cast<MNN::CV::ImageFormat>(dest);
        config.filterType = static_cast<MNN::CV::Filter>(filter);
        config.wrap = static_cast<MNN::CV::Wrap>(wrap);
        process.reset(MNN::CV::ImageProcess::create(config));
        if (!process) return false;
        MNN::CV::Matrix transform;
        transform.set9(values);
        process->setMatrix(transform);
        return true;
    }

    bool convert(const void* pixels, int width, int height, int stride) {
        // Commit only a successful conversion. A backend can fail after partial writes.
        MNN::Tensor output(tensor, tensor->getDimensionType(), true);
        if (!output.host<uint8_t>() || checkedElements(&output, tensor->getType()) * tensor->getType().bytes() != bytes ||
            process->convert(static_cast<const unsigned char*>(pixels), width, height, stride, &output) != MNN::NO_ERROR) {
            return false;
        }
        memcpy(tensor->host<uint8_t>(), output.host<uint8_t>(), bytes);
        return true;
    }
};

struct LockedBitmap {
    JNIEnv* env;
    jobject bitmap;
    ~LockedBitmap() { AndroidBitmap_unlockPixels(env, bitmap); }
};
} // namespace

extern "C" JNIEXPORT jboolean JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeConvertBufferToTensor(
    JNIEnv* env, jclass, jbyteArray data, jint width, jint height, jlong tensorPtr, jint srcType,
    jint destFormat, jint filterType, jint wrap, jfloatArray matrix, jfloatArray mean, jfloatArray normal) {
    try {
        if (!data) return JNI_FALSE;
        const int stride = checkedImageLayout(width, height, srcType, 0, env->GetArrayLength(data));
        ImageTarget target{reinterpret_cast<MNN::Tensor*>(tensorPtr)};
        if (env->ExceptionCheck() || !stride ||
            !target.prepare(env, srcType, destFormat, filterType, wrap, matrix, mean, normal)) return JNI_FALSE;

        const auto release = [&](jbyte* p) { env->ReleaseByteArrayElements(data, p, JNI_ABORT); };
        std::unique_ptr<jbyte, decltype(release)> pixels(env->GetByteArrayElements(data, nullptr), release);
        return pixels && !env->ExceptionCheck() && target.convert(pixels.get(), width, height, stride);
    } catch (...) {
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_ai_assistance_mnn_MNNNetNative_nativeConvertBitmapToTensor(
    JNIEnv* env, jclass, jobject bitmap, jlong tensorPtr, jint destFormat, jint filterType, jint wrap,
    jfloatArray matrix, jfloatArray mean, jfloatArray normal) {
    try {
        AndroidBitmapInfo info{};
        if (!bitmap || AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            env->ExceptionCheck() || info.width > INT_MAX || info.height > INT_MAX ||
            !info.stride || info.stride > INT_MAX) return JNI_FALSE;
        int source;
        switch (info.format) {
            case ANDROID_BITMAP_FORMAT_RGBA_8888: source = MNN::CV::RGBA; break;
            case ANDROID_BITMAP_FORMAT_A_8: source = MNN::CV::GRAY; break;
            default: return JNI_FALSE;
        }
        ImageTarget target{reinterpret_cast<MNN::Tensor*>(tensorPtr)};
        if (!checkedImageLayout(info.width, info.height, source, info.stride, INT_MAX) ||
            !target.prepare(env, source, destFormat, filterType, wrap, matrix, mean, normal)) return JNI_FALSE;

        void* pixels = nullptr;
        if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
        LockedBitmap lock{env, bitmap};
        return pixels && !env->ExceptionCheck() && target.convert(pixels, info.width, info.height, info.stride);
    } catch (...) {
        return JNI_FALSE;
    }
}
