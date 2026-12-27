#include "JniBridge.h"
#include <android/log.h>
#include "dragonBones/DragonBonesHeaders.h"
#include "opengl/OpenGLFactory.h"
#include "opengl/OpenGLSlot.h"
#include "thirdParty/stb/stb_image.h"
#include <GLES2/gl2.h>
#include <string>
#include <vector>
#include <cstring>
#include <climits>
#include <memory>
#include <mutex>
#include <thread>
#include <utility>
#include "rapidjson/document.h"
#include "rapidjson/error/en.h"

#define LOG_TAG "DragonBonesJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {
    struct JniBridgeInstance {
        dragonBones::DragonBones* dragonBones = nullptr;
        dragonBones::Armature* armature = nullptr;
        dragonBones::opengl::OpenGLFactory* factory = nullptr;
        // 当前 JSONDataParser 用 new char[] 生成帧数据，随模型保活到工厂清理后再成对释放。
        std::unique_ptr<const char[]> frameData;
        
        // OpenGL ES 2.0 rendering variables
        GLuint programId = 0;
        GLuint textureId = 0;
        std::thread::id glThread;
        GLint positionLocation = -1;
        GLint texCoordLocation = -1;
        GLint mvpMatrixLocation = -1;
        GLint textureLocation = -1;
        GLfloat projectionMatrix[16];

        // Armature transform
        float worldScale = 0.5f;
        float worldTranslateX = 0.0f;
        float worldTranslateY = 0.0f;

        // Buffers to hold data, loaded off the GL thread
        std::vector<char> dragonBonesDataBuffer;
        std::vector<char> textureJsonBuffer;
        std::vector<char> texturePngDataBuffer;
        
        // State flags to handle race condition between surface creation and data loading
        bool isDataLoaded = false;
        bool isGlReady = false;

        void releaseArmature(bool deleteTexture) {
            if (armature) {
                // dispose 仅排队。先退出时钟并归还骨架，之后才能清空工厂持有的数据。
                dragonBones->getClock()->remove(armature);
                armature->dispose();
                dragonBones->advanceTime(0.0f);
                armature = nullptr;
            }
            if (deleteTexture && textureId) glDeleteTextures(1, &textureId);
            textureId = 0;
            if (factory) factory->clear();
            frameData.reset();
        }

        ~JniBridgeInstance() {
            // detach 等 GL 线程退出后只能清理 CPU 资源，旧上下文的名字不能在新上下文删除。
            const bool current = glThread == std::this_thread::get_id() && glGetString(GL_VERSION);
            releaseArmature(current);
            if (dragonBones) {
                delete dragonBones;
                dragonBones = nullptr;
            }
            if (factory) {
                delete factory;
                factory = nullptr;
            }
            
            if (current && programId) {
                glDeleteProgram(programId);
                programId = 0;
            }
        }
    };

    // 变更与绘制由持有者的 GL 线程串行化。同步查询只短暂借用当前模型。
    std::mutex modelMutex;
    JniBridgeInstance* liveInstance = nullptr;

    JniBridgeInstance* getInstance() { return liveInstance; }

    void fail(JNIEnv* env, const char* message) {
        if (env->ExceptionCheck()) return;
        auto error = env->FindClass("java/lang/IllegalStateException");
        if (error) env->ThrowNew(error, message);
    }

    bool readName(JNIEnv* env, jstring value, std::string& target) {
        if (!value || env->ExceptionCheck()) return false;
        const char* chars = env->GetStringUTFChars(value, nullptr);
        if (!chars) return false;
        try {
            target.assign(chars);
        } catch (...) {
            env->ReleaseStringUTFChars(value, chars);
            fail(env, "Could not read DragonBones name");
            return false;
        }
        env->ReleaseStringUTFChars(value, chars);
        return !env->ExceptionCheck();
    }

    void initialize(JniBridgeInstance& value) {
        value.factory = new dragonBones::opengl::OpenGLFactory();
        value.dragonBones = new dragonBones::DragonBones(value.factory);
        value.factory->setDragonBones(value.dragonBones);
    }

    enum class ModelPart { Skeleton, Atlas, Image };

    bool copyData(JNIEnv* env, jbyteArray input, std::vector<char>& output, ModelPart part) {
        if (!input) return false;
        const jsize length = env->GetArrayLength(input);
        if (env->ExceptionCheck() || length <= 0) return false;
        const bool text = part != ModelPart::Image;
        output.resize(static_cast<size_t>(length) + (text ? 1 : 0));
        env->GetByteArrayRegion(input, 0, length, reinterpret_cast<jbyte*>(output.data()));
        if (env->ExceptionCheck()) return false;
        if (text) {
            output[length] = '\0';
            rapidjson::Document doc;
            if (std::memchr(output.data(), '\0', length) ||
                doc.Parse(output.data()).HasParseError() || !doc.IsObject()) return false;
            if (part == ModelPart::Skeleton) {
                // 与本地 DataParser::DATA_VERSIONS 一致，避免进入不支持版本的断言。
                const auto supported = [&](const char* key) {
                    if (!doc.HasMember(key) || !doc[key].IsString()) return false;
                    const std::string version = doc[key].GetString();
                    return version == "4.0" || version == "4.5" || version == "5.0" || version == "5.5";
                };
                if ((!supported("version") && !supported("compatibleVersion")) ||
                    !doc.HasMember("armature") || !doc["armature"].IsArray() ||
                    doc["armature"].Empty()) return false;
            } else if (doc.HasMember("SubTexture") && !doc["SubTexture"].IsArray()) {
                return false;
            }
        }
        return true;
    }
    
    struct TextureUpload {
        GLint alignment = 4;
        TextureUpload() {
            glGetIntegerv(GL_UNPACK_ALIGNMENT, &alignment);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        }
        ~TextureUpload() { glPixelStorei(GL_UNPACK_ALIGNMENT, alignment); }
    };

    // 辅助函数：创建和编译着色器
    GLuint compileShader(GLenum type, const char* source) {
        GLuint shader = glCreateShader(type);
        glShaderSource(shader, 1, &source, nullptr);
        glCompileShader(shader);
        
        // 检查编译状态
        GLint success;
        glGetShaderiv(shader, GL_COMPILE_STATUS, &success);
        if (!success) {
            GLchar infoLog[512];
            glGetShaderInfoLog(shader, sizeof(infoLog), nullptr, infoLog);
            LOGE("Shader compilation failed: %s", infoLog);
            glDeleteShader(shader);
            return 0;
        }
        return shader;
    }
    
    // 辅助函数：创建着色器程序
    GLuint createShaderProgram() {
        // 顶点着色器
        const char* vertexShaderSource = 
            "attribute vec2 a_position;\n"
            "attribute vec2 a_texCoord;\n"
            "varying vec2 v_texCoord;\n"
            "uniform mat4 u_mvpMatrix;\n"
            "void main() {\n"
            "  gl_Position = u_mvpMatrix * vec4(a_position, 0.0, 1.0);\n"
            "  v_texCoord = a_texCoord;\n"
            "}\n";
        
        // 片段着色器
        const char* fragmentShaderSource = 
            "precision mediump float;\n"
            "varying vec2 v_texCoord;\n"
            "uniform sampler2D u_texture;\n"
            "void main() {\n"
            "  gl_FragColor = texture2D(u_texture, v_texCoord);\n"
            "}\n";
        
        GLuint vertexShader = compileShader(GL_VERTEX_SHADER, vertexShaderSource);
        if (!vertexShader) return 0;
        
        GLuint fragmentShader = compileShader(GL_FRAGMENT_SHADER, fragmentShaderSource);
        if (!fragmentShader) {
            glDeleteShader(vertexShader);
            return 0;
        }
        
        GLuint program = glCreateProgram();
        glAttachShader(program, vertexShader);
        glAttachShader(program, fragmentShader);
        glLinkProgram(program);
        
        GLint success;
        glGetProgramiv(program, GL_LINK_STATUS, &success);
        if (!success) {
            GLchar infoLog[512];
            glGetProgramInfoLog(program, sizeof(infoLog), nullptr, infoLog);
            LOGE("Shader program linking failed: %s", infoLog);
            glDeleteProgram(program);
            program = 0;
        }
        
        glDeleteShader(vertexShader);
        glDeleteShader(fragmentShader);
        
        return program;
    }
    
    // 辅助函数：创建正交投影矩阵
    void createOrthographicMatrix(float left, float right, float bottom, float top, float near, float far, float* matrix) {
        // 列主序矩阵
        matrix[0] = 2.0f / (right - left);
        matrix[1] = 0.0f;
        matrix[2] = 0.0f;
        matrix[3] = 0.0f;
        
        matrix[4] = 0.0f;
        matrix[5] = 2.0f / (top - bottom);
        matrix[6] = 0.0f;
        matrix[7] = 0.0f;
        
        matrix[8] = 0.0f;
        matrix[9] = 0.0f;
        matrix[10] = -2.0f / (far - near);
        matrix[11] = 0.0f;
        
        matrix[12] = -(right + left) / (right - left);
        matrix[13] = -(top + bottom) / (top - bottom);
        matrix[14] = -(far + near) / (far - near);
        matrix[15] = 1.0f;
    }
    
    void createIdentityMatrix(float* matrix) {
        matrix[0] = 1.0f; matrix[4] = 0.0f; matrix[8] = 0.0f; matrix[12] = 0.0f;
        matrix[1] = 0.0f; matrix[5] = 1.0f; matrix[9] = 0.0f; matrix[13] = 0.0f;
        matrix[2] = 0.0f; matrix[6] = 0.0f; matrix[10] = 1.0f; matrix[14] = 0.0f;
        matrix[3] = 0.0f; matrix[7] = 0.0f; matrix[11] = 0.0f; matrix[15] = 1.0f;
    }

    void createTranslateMatrix(float* matrix, float tx, float ty, float tz) {
        createIdentityMatrix(matrix);
        matrix[12] = tx;
        matrix[13] = ty;
        matrix[14] = tz;
    }
    
    void createScaleMatrix(float* matrix, float sx, float sy, float sz) {
        createIdentityMatrix(matrix);
        matrix[0] = sx;
        matrix[5] = sy;
        matrix[10] = sz;
    }
    
    // 辅助函数：将 DragonBones 2D 矩阵转换为 OpenGL 4x4 矩阵
    void convertDBMatrixToGL(const dragonBones::Matrix& dbMatrix, float* glMatrix) {
        createIdentityMatrix(glMatrix);
        glMatrix[0] = dbMatrix.a;
        glMatrix[1] = dbMatrix.b;
        glMatrix[4] = dbMatrix.c;
        glMatrix[5] = dbMatrix.d;
        glMatrix[12] = dbMatrix.tx;
        glMatrix[13] = dbMatrix.ty;
    }

    // 辅助函数：矩阵乘法
    void multiplyMatrices(const float* a, const float* b, float* result) {
        float res[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                res[j * 4 + i] = 0.0f;
                for (int k = 0; k < 4; k++) {
                    res[j * 4 + i] += a[k * 4 + i] * b[j * 4 + k];
                }
            }
        }
        memcpy(result, res, sizeof(res));
    }

    void _tryBuildArmature(JniBridgeInstance* instance) {
        if (!instance->isGlReady || !instance->isDataLoaded || instance->armature) {
            return;
        }

        LOGI("Creating armature on GL thread...");
        
        // The factory might have old data, clear it before parsing new data.
        instance->factory->clear();

        std::pair<void*, int> textureInfo = {instance->texturePngDataBuffer.data(), (int)instance->texturePngDataBuffer.size()};
        int width = 0, height = 0, channels = 0;
        GLint limit = 0;
        glGetIntegerv(GL_MAX_TEXTURE_SIZE, &limit);
        // OpenGLFactory 只上传 RGB/RGBA。其他格式也可能得到非零纹理名，但没有像素。
        if (!stbi_info_from_memory(static_cast<const stbi_uc*>(textureInfo.first), textureInfo.second,
                                   &width, &height, &channels) ||
            (channels != 3 && channels != 4) || width <= 0 || height <= 0 ||
            width > limit || height > limit || width > INT_MAX / channels / height) return;
        TextureUpload upload;
        auto* textureAtlasData = instance->factory->parseTextureAtlasData(instance->textureJsonBuffer.data(), &textureInfo);
        if (!textureAtlasData) {
            LOGE("Failed to parse texture atlas data.");
            return;
        }
        instance->textureId = static_cast<dragonBones::opengl::OpenGLTextureAtlasData*>(textureAtlasData)->textureID;
        if (!instance->textureId || glGetError() != GL_NO_ERROR) return;

        auto* dragonBonesData = instance->factory->parseDragonBonesData(instance->dragonBonesDataBuffer.data());
        if (!dragonBonesData) {
            LOGE("Failed to parse DragonBones data.");
            return;
        }

        // 仅接受 JSON。保留各数组的借用地址，避免 DragonBonesData::_onClear 使用单对象 delete。
        instance->frameData.reset(dragonBonesData->binary);
        dragonBonesData->binary = nullptr;
        const auto& armatureNames = dragonBonesData->getArmatureNames();
        std::string armatureNameToBuild;
        if (!armatureNames.empty()) {
            bool dragonFound = false;
            for (const auto& name : armatureNames) {
                if (name == "Dragon") {
                    armatureNameToBuild = name;
                    dragonFound = true;
                    break;
                }
            }
            if (!dragonFound) {
                armatureNameToBuild = armatureNames[0]; 
            }
        }

        if (armatureNameToBuild.empty()) {
            LOGE("No armatures found in DragonBones data.");
            return;
        }

        auto* armatureObject = instance->factory->buildArmature(armatureNameToBuild, "", "", dragonBonesData->name);
        if (armatureObject)
        {
            instance->armature = armatureObject;
            LOGI("Armature '%s' built at %p, instance is %p", armatureNameToBuild.c_str(), instance->armature, instance);
            instance->dragonBones->getClock()->add(armatureObject);
            // Reset animation to force armature to setup pose.
            // This overrides any "defaultActions" in the data file (e.g., auto-playing an empty animation),
            // which can cause rendering issues for some models.
            armatureObject->getAnimation()->reset();
        } else {
            LOGE("Failed to build armature '%s'.", armatureNameToBuild.c_str());
        }
    }
}

// Global variables for DragonBones
static float viewportWidth = 0.0f;
static float viewportHeight = 0.0f;

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_init(JNIEnv *env, jclass clazz) {
    std::lock_guard<std::mutex> lock(modelMutex);
    if (liveInstance) return;
    try {
        std::unique_ptr<JniBridgeInstance> next(new JniBridgeInstance());
        initialize(*next);
        liveInstance = next.release();
    } catch (...) {
        fail(env, "Could not initialize DragonBones");
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_loadDragonBones(JNIEnv *env, jclass clazz, jbyteArray skeleton_data, jbyteArray texture_json_data, jbyteArray texture_png_data) {
    auto* current = getInstance();
    if (!current || !current->isGlReady) return fail(env, "DragonBones surface is unavailable");
    try {
        // 先完整建立候选。失败时归还候选的纹理和骨架，旧模型不会成为新请求的成功结果。
        JniBridgeInstance next;
        if (!copyData(env, skeleton_data, next.dragonBonesDataBuffer, ModelPart::Skeleton) ||
            !copyData(env, texture_json_data, next.textureJsonBuffer, ModelPart::Atlas) ||
            !copyData(env, texture_png_data, next.texturePngDataBuffer, ModelPart::Image)) {
            return fail(env, "Invalid DragonBones model data");
        }
        initialize(next);
        next.glThread = current->glThread;
        next.isGlReady = next.isDataLoaded = true;
        _tryBuildArmature(&next);
        if (!next.armature) return fail(env, "Could not load DragonBones model");

        std::lock_guard<std::mutex> lock(modelMutex);
        std::swap(current->armature, next.armature);
        std::swap(current->factory, next.factory);
        std::swap(current->dragonBones, next.dragonBones);
        std::swap(current->textureId, next.textureId);
        current->frameData.swap(next.frameData);
        current->dragonBonesDataBuffer.swap(next.dragonBonesDataBuffer);
        current->textureJsonBuffer.swap(next.textureJsonBuffer);
        current->texturePngDataBuffer.swap(next.texturePngDataBuffer);
        current->isDataLoaded = true;
    } catch (...) {
        fail(env, "Could not prepare DragonBones model");
    }
}

// GLSurfaceView 在宿主线程负责暂停和恢复。这两个兼容入口不再创建实例。
JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onPause(JNIEnv *env, jclass clazz) {}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onResume(JNIEnv *env, jclass clazz) {}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onDestroy(JNIEnv *env, jclass clazz) {
    std::unique_ptr<JniBridgeInstance> old;
    {
        std::lock_guard<std::mutex> lock(modelMutex);
        old.reset(liveInstance);
        liveInstance = nullptr;
    }
    viewportWidth = viewportHeight = 0;
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onSurfaceCreated(JNIEnv *env, jclass clazz) try {
    std::lock_guard<std::mutex> lock(modelMutex);
    auto* instance = getInstance();
    if (!instance) return fail(env, "DragonBones is not initialized");

    // EGL 重新建上下文时旧名字已失效，不能再用它们删除对象。
    instance->isGlReady = false;
    instance->programId = 0;
    instance->releaseArmature(false);
    instance->glThread = std::this_thread::get_id();

    // 1. Setup GL State
    glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    
    // 2. Create shader program
    instance->programId = createShaderProgram();
    if (!instance->programId) {
        return fail(env, "Could not create DragonBones shader");
    }

    // 3. Get shader locations
    instance->positionLocation = glGetAttribLocation(instance->programId, "a_position");
    instance->texCoordLocation = glGetAttribLocation(instance->programId, "a_texCoord");
    instance->mvpMatrixLocation = glGetUniformLocation(instance->programId, "u_mvpMatrix");
    instance->textureLocation = glGetUniformLocation(instance->programId, "u_texture");
    
    if (instance->positionLocation < 0 || instance->texCoordLocation < 0 || 
        instance->mvpMatrixLocation < 0 || instance->textureLocation < 0) {
        return fail(env, "Could not link DragonBones shader");
    }

    instance->isGlReady = true;
    _tryBuildArmature(instance);
    if (instance->isDataLoaded && !instance->armature) {
        return fail(env, "Could not restore DragonBones model");
    }
} catch (...) {
    fail(env, "Could not restore DragonBones surface");
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onSurfaceChanged(JNIEnv *env, jclass clazz, jint width, jint height) {
    auto* instance = getInstance();
    if (instance) {
        glViewport(0, 0, width, height);
        viewportWidth = (float)width;
        viewportHeight = (float)height;
        // Create the projection matrix to map pixel coordinates to screen space
        createOrthographicMatrix(0.0f, (float)width, (float)height, 0.0f, -1.0f, 1.0f, instance->projectionMatrix);
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_onDrawFrame(JNIEnv *env, jclass clazz) {
    auto* instance = getInstance();
    if (instance && instance->dragonBones)
    {
        instance->dragonBones->advanceTime(1.0f / 60.0f);

        if (instance->armature) {
            // 1. Clear the screen
            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);

            // 2. Setup the rendering program and global GL state
            glUseProgram(instance->programId);
            glEnableVertexAttribArray(instance->positionLocation);
            glEnableVertexAttribArray(instance->texCoordLocation);
            
            glActiveTexture(GL_TEXTURE0);
            glUniform1i(instance->textureLocation, 0);
            
            // 3. Create a "view" matrix to scale and center the entire armature
            float viewMatrix[16], scaleM[16], transM[16];
            createScaleMatrix(scaleM, instance->worldScale, instance->worldScale, 1.0f);
            createTranslateMatrix(transM, (viewportWidth / 2.0f) + instance->worldTranslateX, (viewportHeight / 2.0f) + instance->worldTranslateY, 0.0f);
            multiplyMatrices(transM, scaleM, viewMatrix);
            
            // 4. Render each slot
            const auto& slots = instance->armature->getSlots();

            int renderedSlots = 0;
            for (const auto& slot : slots) {
                if (!slot) {
                    LOGW("onDrawFrame: Skipping null slot.");
                    continue;
                }

                if (!slot->getVisible()) {
                    LOGW("onDrawFrame: Slot '%s' is not visible.", slot->getName().c_str());
                    continue;
                }

                if (!slot->getDisplay()) {
                    // LOGW("onDrawFrame: Slot '%s' has no display object.", slot->getName().c_str());
                    continue;
                }
                
                auto* openglSlot = static_cast<dragonBones::opengl::OpenGLSlot*>(slot);
                if (!openglSlot) {
                    LOGW("onDrawFrame: Slot '%s' could not be cast to OpenGLSlot.", slot->getName().c_str());
                    continue;
                }

                if (openglSlot->vertices.empty() || openglSlot->indices.empty() || openglSlot->textureID == 0) {
                    LOGW("onDrawFrame: Skipping slot '%s' due to empty buffers or texture ID 0 (vertices: %zu, indices: %zu, textureID: %u)",
                        slot->getName().c_str(), openglSlot->vertices.size(), openglSlot->indices.size(), openglSlot->textureID);
                    continue;
                }

                // A. Get this slot's unique transformation matrix
                float slotModelMatrix[16];
                if (openglSlot->isSkinned)
                {
                    createIdentityMatrix(slotModelMatrix);
                }
                else
                {
                    convertDBMatrixToGL(slot->globalTransformMatrix, slotModelMatrix);
                }

                // B. Create the final MVP matrix: MVP = Projection * View * SlotModel
                float pvMatrix[16], mvpMatrix[16];
                multiplyMatrices(instance->projectionMatrix, viewMatrix, pvMatrix);
                multiplyMatrices(pvMatrix, slotModelMatrix, mvpMatrix);
                
                // C. Pass the final matrix to the shader
                glUniformMatrix4fv(instance->mvpMatrixLocation, 1, GL_FALSE, mvpMatrix);
                
                // D. Bind the texture and draw
                glBindTexture(GL_TEXTURE_2D, openglSlot->textureID);
                
                const GLsizei stride = 4 * sizeof(float);
                glVertexAttribPointer(instance->positionLocation, 2, GL_FLOAT, GL_FALSE, stride, openglSlot->vertices.data());
                glVertexAttribPointer(instance->texCoordLocation, 2, GL_FLOAT, GL_FALSE, stride, (const GLvoid*)(openglSlot->vertices.data() + 2));
                
                glDrawElements(GL_TRIANGLES, openglSlot->indices.size(), GL_UNSIGNED_SHORT, openglSlot->indices.data());
                renderedSlots++;
            }
            
            if (renderedSlots == 0 && !slots.empty()) {
                LOGW("onDrawFrame: Rendered 0 slots out of %zu.", slots.size());
            }
            
            // 5. Cleanup
            glDisableVertexAttribArray(instance->positionLocation);
            glDisableVertexAttribArray(instance->texCoordLocation);
        }
    }
}

JNIEXPORT jobjectArray JNICALL
Java_com_dragonbones_JniBridge_getAnimationNames(JNIEnv *env, jclass clazz) {
    std::lock_guard<std::mutex> lock(modelMutex);
    auto* instance = getInstance();
    if (!instance || !instance->armature) return nullptr;

    const auto& names = instance->armature->getAnimation()->getAnimationNames();
    if (names.empty()) return nullptr;
    if (names.size() > INT_MAX) {
        fail(env, "Too many DragonBones animations");
        return nullptr;
    }
    jclass stringClass = env->FindClass("java/lang/String");
    if (!stringClass || env->ExceptionCheck()) return nullptr;
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(names.size()), stringClass, nullptr);
    if (!result || env->ExceptionCheck()) return nullptr;
    for (size_t i = 0; i < names.size(); ++i) {
        jstring name = env->NewStringUTF(names[i].c_str());
        if (!name || env->ExceptionCheck()) return nullptr;
        env->SetObjectArrayElement(result, static_cast<jsize>(i), name);
        env->DeleteLocalRef(name);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

JNIEXPORT jfloat JNICALL
Java_com_dragonbones_JniBridge_getAnimationDuration(JNIEnv *env, jclass clazz, jstring animation_name) {
    if (!animation_name) return 0.0f;
    std::unique_lock<std::mutex> lock(modelMutex, std::try_to_lock);
    if (!lock || !liveInstance || !liveInstance->armature) return 0.0f;

    std::string name;
    if (!readName(env, animation_name, name)) return 0.0f;
    const auto& animations = liveInstance->armature->getAnimation()->getAnimations();
    const auto it = animations.find(name);
    return it != animations.end() && it->second ? it->second->duration : 0.0f;
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_fadeInAnimation(JNIEnv *env, jclass clazz, jstring animation_name, jint layer, jint loop, jfloat fade_in_time) {
    auto* instance = getInstance();
    if (!instance || !instance->armature) {
        return;
    }

    std::string name;
    if (!readName(env, animation_name, name)) return;

    // playTimes: -1 means use default value, 0 means loop infinitely, [1~N] means repeat N times.
    // The `loop` parameter from Kotlin is: 0 for infinite, 1 for once, etc. This maps directly to playTimes.
    int playTimes = (int)loop;

    // Use fadeIn to enable blending and layering.
    // Set fadeOutMode to None to prevent animations on different layers from stopping each other.
    // Use SameLayerAndGroup if you want an animation to replace another on the same layer.
    if(instance->armature->getAnimation()->fadeIn(name, (float)fade_in_time, playTimes, (int)layer, "", dragonBones::AnimationFadeOutMode::SameLayerAndGroup)) {
        LOGI("Fading in animation: '%s' on layer %d, loop: %d, fade: %f", name.c_str(), (int)layer, playTimes, (float)fade_in_time);
    } else {
        LOGW("Animation not found: '%s'", name.c_str());
    }
}

JNIEXPORT jstring JNICALL
Java_com_dragonbones_JniBridge_containsPoint(JNIEnv *env, jclass clazz, jfloat x, jfloat y) {
    auto* instance = getInstance();
    if (!instance || !instance->armature) {
        return nullptr;
    }

    // Convert screen coordinates to armature space coordinates
    const float armatureX = (x - (viewportWidth / 2.0f) - instance->worldTranslateX) / instance->worldScale;
    const float armatureY = (y - (viewportHeight / 2.0f) - instance->worldTranslateY) / instance->worldScale;

    auto* slot = instance->armature->containsPoint(armatureX, armatureY);
    if (slot) {
        return env->NewStringUTF(slot->getName().c_str());
    }

    return nullptr;
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_setWorldScale(JNIEnv *env, jclass clazz, jfloat scale) {
    auto* instance = getInstance();
    if (instance) {
        instance->worldScale = scale;
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_setWorldTranslation(JNIEnv *env, jclass clazz, jfloat x, jfloat y) {
    auto* instance = getInstance();
    if (instance) {
        instance->worldTranslateX = x;
        instance->worldTranslateY = y;
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_overrideBonePosition(JNIEnv *env, jclass clazz, jstring bone_name, jfloat x, jfloat y) {
    auto* instance = getInstance();
    if (!instance || !instance->armature) return;

    std::string name;
    if (!readName(env, bone_name, name)) return;
    auto* bone = instance->armature->getBone(name);

    if (bone) {
        // Convert screen coordinates to armature space
        const float armatureX = (x - (viewportWidth / 2.0f) - instance->worldTranslateX) / instance->worldScale;
        const float armatureY = (y - (viewportHeight / 2.0f) - instance->worldTranslateY) / instance->worldScale;

        bone->offsetMode = dragonBones::OffsetMode::Override;
        bone->offset.x = armatureX;
        bone->offset.y = armatureY;
        bone->invalidUpdate();
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_resetBone(JNIEnv *env, jclass clazz, jstring bone_name) {
    auto* instance = getInstance();
    if (!instance || !instance->armature) return;

    std::string name;
    if (!readName(env, bone_name, name)) return;
    auto* bone = instance->armature->getBone(name);

    if (bone) {
        bone->offsetMode = dragonBones::OffsetMode::None;
        bone->invalidUpdate();
    }
}

JNIEXPORT void JNICALL
Java_com_dragonbones_JniBridge_stopAnimation(JNIEnv *env, jclass clazz, jstring animation_name) {
    auto* instance = getInstance();
    if (!instance || !instance->armature || !instance->armature->getAnimation()) {
        return;
    }

    std::string name;
    if (!readName(env, animation_name, name)) return;

    LOGI("Stopping animation: '%s' via JNI call.", name.c_str());
    instance->armature->getAnimation()->stop(name);
}
