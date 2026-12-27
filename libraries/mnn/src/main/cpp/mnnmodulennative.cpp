//
//  mnnmodulennative.cpp
//  MNN Module API JNI wrapper
//
//  Created for handling dynamic shape models
//

#include <jni.h>
#include <string.h>
#include <android/log.h>
#include <MNN/expr/Module.hpp>
#include <MNN/expr/Executor.hpp>
#include <MNN/expr/ExprCreator.hpp>
#include <climits>
#include <memory>
#include <vector>

#define TAG "MNNModuleNative"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

using namespace MNN;
using namespace MNN::Express;

// 辅助函数：Java String 转 C++ string vector
std::vector<std::string> jstringArrayToVector(JNIEnv* env, jobjectArray jarray) {
    std::vector<std::string> result;
    if (jarray == nullptr) {
        return result;
    }
    
    jsize size = env->GetArrayLength(jarray);
    for (jsize i = 0; i < size; i++) {
        jstring jstr = (jstring)env->GetObjectArrayElement(jarray, i);
        if (jstr != nullptr) {
            const char* str = env->GetStringUTFChars(jstr, nullptr);
            result.push_back(std::string(str));
            env->ReleaseStringUTFChars(jstr, str);
            env->DeleteLocalRef(jstr);
        }
    }
    return result;
}

// 创建Module从文件
extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeCreateModuleFromFile(
    JNIEnv* env, jclass clazz,
    jstring jfilePath,
    jobjectArray jinputs,
    jobjectArray joutputs,
    jint forwardType,
    jint numThread,
    jint precision,
    jint memoryMode) {
    
    try {
        // 获取文件路径
        const char* filePath = env->GetStringUTFChars(jfilePath, nullptr);
        std::string modelPath(filePath);
        env->ReleaseStringUTFChars(jfilePath, filePath);
        
        // 获取输入输出名称
        std::vector<std::string> inputNames = jstringArrayToVector(env, jinputs);
        std::vector<std::string> outputNames = jstringArrayToVector(env, joutputs);
        
        LOGD("Loading module from: %s", modelPath.c_str());
        LOGD("Input names: %zu, Output names: %zu", inputNames.size(), outputNames.size());
        
        // 配置RuntimeManager
        ScheduleConfig config;
        config.type = (MNNForwardType)forwardType;
        config.numThread = numThread;
        
        BackendConfig backendConfig;
        backendConfig.precision = (BackendConfig::PrecisionMode)precision;
        backendConfig.memory = (BackendConfig::MemoryMode)memoryMode;
        config.backendConfig = &backendConfig;
        
        // 创建RuntimeManager
        std::shared_ptr<Executor::RuntimeManager> rtmgr(
            Executor::RuntimeManager::createRuntimeManager(config)
        );
        
        if (!rtmgr) {
            LOGE("Failed to create RuntimeManager");
            return 0;
        }
        
        // 设置为Module mode
        rtmgr->setMode(Interpreter::Session_Input_Inside);
        
        // 配置Module
        Module::Config moduleConfig;
        moduleConfig.shapeMutable = true;
        moduleConfig.rearrange = true;
        
        // 加载Module
        Module* module = Module::load(
            inputNames,
            outputNames,
            modelPath.c_str(),
            rtmgr,
            &moduleConfig
        );
        
        if (!module) {
            LOGE("Failed to create module from file: %s", modelPath.c_str());
            return 0;
        }
        
        LOGD("Module created successfully");
        return reinterpret_cast<jlong>(module);
        
    } catch (const std::exception& e) {
        LOGE("Exception in nativeCreateModuleFromFile: %s", e.what());
        return 0;
    } catch (...) {
        LOGE("Unknown exception in nativeCreateModuleFromFile");
        return 0;
    }
}

// 释放Module
extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeReleaseModule(
    JNIEnv* env, jclass clazz, jlong modulePtr) {
    
    if (modulePtr == 0) {
        return;
    }
    
    try {
        Module* module = reinterpret_cast<Module*>(modulePtr);
        Module::destroy(module);
        LOGD("Module released");
    } catch (const std::exception& e) {
        LOGE("Exception in nativeReleaseModule: %s", e.what());
    }
}

// 前向推理
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeForward(
    JNIEnv* env, jclass clazz,
    jlong modulePtr,
    jlongArray jinputVarPtrs) {
    
    if (modulePtr == 0) {
        LOGE("Invalid module pointer");
        return nullptr;
    }
    
    try {
        Module* module = reinterpret_cast<Module*>(modulePtr);
        
        // 获取输入VARP指针数组
        jsize inputCount = env->GetArrayLength(jinputVarPtrs);
        jlong* inputPtrs = env->GetLongArrayElements(jinputVarPtrs, nullptr);
        
        // 构造输入VARP向量
        std::vector<VARP> inputs;
        for (jsize i = 0; i < inputCount; i++) {
            VARP* varPtr = reinterpret_cast<VARP*>(inputPtrs[i]);
            if (varPtr) {
                inputs.push_back(*varPtr);
            }
        }
        env->ReleaseLongArrayElements(jinputVarPtrs, inputPtrs, JNI_ABORT);
        
        // 执行推理
        std::vector<VARP> outputs = module->onForward(inputs);
        
        // 返回输出VARP指针数组
        jlongArray joutputPtrs = env->NewLongArray(outputs.size());
        if (joutputPtrs) {
            std::vector<jlong> outputPtrs;
            for (auto& var : outputs) {
                VARP* varPtr = new VARP(var);
                outputPtrs.push_back(reinterpret_cast<jlong>(varPtr));
            }
            env->SetLongArrayRegion(joutputPtrs, 0, outputPtrs.size(), outputPtrs.data());
        }
        
        return joutputPtrs;
        
    } catch (const std::exception& e) {
        LOGE("Exception in nativeForward: %s", e.what());
        return nullptr;
    }
}

namespace {
// MNN stores at most eight dimensions. NC4HW4 maps include padded channels.
int checkedElements(const std::vector<int>& shape, int order, int bytes) {
    if (shape.size() > 8 || (order != NCHW && order != NHWC && order != NC4HW4) ||
        (order == NC4HW4 && shape.size() < 2) || bytes <= 0) return 0;

    int count = 1;
    for (size_t i = 0; i < shape.size(); ++i) {
        int extent = shape[i];
        if (extent <= 0) return 0;
        if (i == 1 && order == NC4HW4) {
            if (extent > INT_MAX - 3) return 0;
            extent = (extent + 3) & ~3;
        }
        if (count > INT_MAX / bytes / extent) return 0;
        count *= extent;
    }
    return count;
}

template <typename T>
int mappedElements(VARP* var) {
    const auto info = var && var->get() ? (*var)->getInfo() : nullptr;
    const auto expected = halide_type_of<T>();
    if (!info || info->type.code != expected.code || info->type.bits != expected.bits ||
        info->type.lanes != 1) return 0;
    const int count = checkedElements(info->dim, info->order, sizeof(T));
    return info->size == count ? count : 0;
}

template <typename T, typename Array, typename ReadRegion>
jboolean writeVariable(JNIEnv* env, jlong handle, Array data, ReadRegion read) {
    try {
        auto* var = reinterpret_cast<VARP*>(handle);
        const int count = mappedElements<T>(var);
        if (!data || count == 0 || env->GetArrayLength(data) != count || env->ExceptionCheck()) {
            return JNI_FALSE;
        }
        // A failed Java copy must not invalidate the previous mapping.
        std::vector<T> input(count);
        (env->*read)(data, 0, count, input.data());
        if (env->ExceptionCheck()) return JNI_FALSE;
        auto* output = (*var)->writeMap<T>();
        if (!output) return JNI_FALSE;
        memcpy(output, input.data(), input.size() * sizeof(T));
        return JNI_TRUE;
    } catch (...) {
        return JNI_FALSE;
    }
}
} // namespace

// 创建输入VARP
extern "C" JNIEXPORT jlong JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeCreateInputVar(
    JNIEnv* env, jclass clazz,
    jintArray jshape,
    jint dataFormat,
    jint dataType) {
    
    try {
        if (!jshape || (dataType != 544 && dataType != 32 && dataType != 264 && dataType != 8)) {
            return 0; // MNNModule.DataType: FLOAT32, INT32, UINT8, INT8.
        }
        const jsize rank = env->GetArrayLength(jshape);
        if (env->ExceptionCheck() || rank > 8) return 0;
        std::vector<int> shape(rank);
        if (rank) env->GetIntArrayRegion(jshape, 0, rank, shape.data());
        if (env->ExceptionCheck() || !checkedElements(shape, dataFormat, (dataType & 0xff) / 8)) {
            return 0;
        }

        // 创建halide_type_t
        halide_type_t dtype;
        dtype.code = (halide_type_code_t)(dataType >> 8);
        dtype.bits = dataType & 0xFF;
        dtype.lanes = 1;
        
        // 创建VARP
        VARP var = _Input(shape, (Dimensionformat)dataFormat, dtype);
        if (!var.get() || !var->getInfo()) return 0;
        return reinterpret_cast<jlong>(new VARP(var));
        
    } catch (const std::exception& e) {
        LOGE("Exception in nativeCreateInputVar: %s", e.what());
        return 0;
    }
}

// 设置VARP数据（float）
extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeSetVarFloatData(
    JNIEnv* env, jclass clazz,
    jlong varPtr,
    jfloatArray jdata) {
    return writeVariable<float>(env, varPtr, jdata, &JNIEnv::GetFloatArrayRegion);
}

// 设置VARP数据（int）
extern "C" JNIEXPORT jboolean JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeSetVarIntData(
    JNIEnv* env, jclass clazz,
    jlong varPtr,
    jintArray jdata) {
    return writeVariable<int>(env, varPtr, jdata, &JNIEnv::GetIntArrayRegion);
}

// 获取VARP数据（float）
extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeGetVarFloatData(
    JNIEnv* env, jclass clazz, jlong varPtr) {
    
    if (varPtr == 0) {
        return nullptr;
    }
    
    try {
        VARP* var = reinterpret_cast<VARP*>(varPtr);
        const int size = mappedElements<float>(var);
        if (size == 0) return nullptr;
        auto ptr = (*var)->readMap<float>();
        
        if (!ptr) {
            LOGE("Failed to read var data");
            return nullptr;
        }
        
        jfloatArray jdata = env->NewFloatArray(size);
        if (jdata) {
            env->SetFloatArrayRegion(jdata, 0, size, ptr);
        }
        
        return env->ExceptionCheck() ? nullptr : jdata;
        
    } catch (const std::exception& e) {
        LOGE("Exception in nativeGetVarFloatData: %s", e.what());
        return nullptr;
    }
}

// 获取VARP形状
extern "C" JNIEXPORT jintArray JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeGetVarShape(
    JNIEnv* env, jclass clazz, jlong varPtr) {
    
    if (varPtr == 0) {
        return nullptr;
    }
    
    try {
        VARP* var = reinterpret_cast<VARP*>(varPtr);
        const auto info = var->get() ? (*var)->getInfo() : nullptr;
        if (!info || info->dim.size() > 8) {
            return nullptr;
        }
        
        jintArray jshape = env->NewIntArray(info->dim.size());
        if (jshape && !info->dim.empty()) {
            env->SetIntArrayRegion(jshape, 0, info->dim.size(), info->dim.data());
        }
        return env->ExceptionCheck() ? nullptr : jshape;
        
    } catch (const std::exception& e) {
        LOGE("Exception in nativeGetVarShape: %s", e.what());
        return nullptr;
    }
}

// 释放VARP
extern "C" JNIEXPORT void JNICALL
Java_com_ai_assistance_mnn_MNNModuleNative_nativeReleaseVar(
    JNIEnv* env, jclass clazz, jlong varPtr) {
    
    if (varPtr == 0) {
        return;
    }
    
    try {
        VARP* var = reinterpret_cast<VARP*>(varPtr);
        delete var;
    } catch (const std::exception& e) {
        LOGE("Exception in nativeReleaseVar: %s", e.what());
    }
}

