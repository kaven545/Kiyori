package com.ai.assistance.mnn

import android.util.Log

/**
 * MNN Net Instance
 * MNN 网络实例，封装了 MNN 推理引擎的核心功能
 */
class MNNNetInstance private constructor(private var netInstance: Long) {

    companion object {
        private const val TAG = "MNNNetInstance"

        /**
         * 从文件创建 MNN 网络实例
         * @param fileName 模型文件路径
         * @return MNN 网络实例，失败返回 null
         */
        @JvmStatic
        fun createFromFile(fileName: String): MNNNetInstance? {
            val instance = MNNNetNative.nativeCreateNetFromFile(fileName)
            if (instance == 0L) {
                Log.e(TAG, "Create Net Failed from file $fileName")
                return null
            }
            return MNNNetInstance(instance)
        }

        /**
         * 从字节数组创建 MNN 网络实例
         * @param buffer 模型数据
         * @return MNN 网络实例，失败返回 null
         */
        @JvmStatic
        fun createFromBuffer(buffer: ByteArray): MNNNetInstance? {
            val instance = MNNNetNative.nativeCreateNetFromBuffer(buffer)
            if (instance == 0L) {
                Log.e(TAG, "Create Net Failed from buffer, buffer maybe null or invalid")
                return null
            }
            return MNNNetInstance(instance)
        }
    }

    /**
     * Session 配置
     */
    data class Config(
        var forwardType: Int = MNNForwardType.FORWARD_CPU.type,
        var numThread: Int = 4,
        var saveTensors: Array<String>? = null,
        var outputTensors: Array<String>? = null
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Config

            if (forwardType != other.forwardType) return false
            if (numThread != other.numThread) return false
            if (saveTensors != null) {
                if (other.saveTensors == null) return false
                if (!saveTensors.contentEquals(other.saveTensors)) return false
            } else if (other.saveTensors != null) return false
            if (outputTensors != null) {
                if (other.outputTensors == null) return false
                if (!outputTensors.contentEquals(other.outputTensors)) return false
            } else if (other.outputTensors != null) return false

            return true
        }

        override fun hashCode(): Int {
            var result = forwardType
            result = 31 * result + numThread
            result = 31 * result + (saveTensors?.contentHashCode() ?: 0)
            result = 31 * result + (outputTensors?.contentHashCode() ?: 0)
            return result
        }
    }

    /**
     * Session 会话
     */
    inner class Session internal constructor(private var sessionInstance: Long) {
        private var reshapePending = false

        private inline fun <T> withSession(block: () -> T): T = synchronized(this@MNNNetInstance) {
            checkValid()
            check(sessionInstance != 0L) { "Session has been released" }
            block()
        }

        private fun checkReady() {
            check(!reshapePending) { "Call Session.reshape() before accessing tensor data" }
        }

        /**
         * Tensor 张量
         */
        inner class Tensor internal constructor(
            private val tensorInstance: Long,
            private val isInput: Boolean
        ) {
            internal constructor(tensorInstance: Long) : this(tensorInstance, false)

            private var data: FloatArray? = null
            private var intData: IntArray? = null
            private var uint8Data: ByteArray? = null

            private fun checkTensor() {
                check(tensorInstance != 0L) { "Tensor is unavailable" }
            }

            private fun <T> withInstance(block: (Long) -> T): T = withSession {
                checkTensor()
                checkReady()
                block(tensorInstance)
            }

            internal fun convertImage(block: (Long) -> Boolean): Boolean =
                isInput && withInstance(block)

            private fun invalidate() {
                data = null
                intData = null
                uint8Data = null
            }

            /**
             * 重塑张量形状
             */
            fun reshape(dims: IntArray) = withSession {
                checkTensor()
                check(isInput) { "Only session inputs can be reshaped" }
                // resizeTensor changes metadata before resizeSession replaces the backing storage.
                reshapePending = true
                invalidate()
                MNNNetNative.nativeReshapeTensor(netInstance, tensorInstance, dims)
            }

            /**
             * 设置整型输入数据
             */
            fun setInputIntData(data: IntArray) = withInstance {
                check(isInput) { "Only session inputs can be written" }
                MNNNetNative.nativeSetInputIntData(netInstance, it, data)
                invalidate()
            }

            /**
             * 设置浮点输入数据
             */
            fun setInputFloatData(data: FloatArray) = withInstance {
                check(isInput) { "Only session inputs can be written" }
                MNNNetNative.nativeSetInputFloatData(netInstance, it, data)
                invalidate()
            }

            /**
             * 获取张量维度
             */
            fun getDimensions(): IntArray = withSession {
                checkTensor()
                MNNNetNative.nativeTensorGetDimensions(tensorInstance)
            }

            /**
             * 获取浮点数据
             */
            fun getFloatData(): FloatArray = withInstance {
                val size = MNNNetNative.nativeTensorGetData(it, null)
                check(size > 0) { "Invalid float tensor" }
                val result = data?.takeIf { array -> array.size == size } ?: FloatArray(size)
                check(MNNNetNative.nativeTensorGetData(it, result) == 1) { "Float tensor copy failed" }
                data = result
                result
            }

            /**
             * 获取整型数据
             */
            fun getIntData(): IntArray = withInstance {
                val size = MNNNetNative.nativeTensorGetIntData(it, null)
                check(size > 0) { "Invalid int tensor" }
                val result = intData?.takeIf { array -> array.size == size } ?: IntArray(size)
                check(MNNNetNative.nativeTensorGetIntData(it, result) == 1) { "Int tensor copy failed" }
                intData = result
                result
            }

            /**
             * 获取数据
             */
            fun getData() {
                getFloatData()
            }

            /**
             * 获取 UINT8 数据
             */
            fun getUINT8Data(): ByteArray = withInstance {
                val size = MNNNetNative.nativeTensorGetUINT8Data(it, null)
                check(size > 0) { "Invalid UINT8 tensor" }
                val result = uint8Data?.takeIf { array -> array.size == size } ?: ByteArray(size)
                check(MNNNetNative.nativeTensorGetUINT8Data(it, result) == 1) { "UINT8 tensor copy failed" }
                uint8Data = result
                result
            }
        }

        /**
         * 在所有输入张量 reshape 后调用此方法
         */
        fun reshape() = withSession {
            reshapePending = true
            check(MNNNetNative.nativeReshapeSession(netInstance, sessionInstance) == 0) { "Session resize failed" }
            reshapePending = false
        }

        /**
         * 运行推理
         */
        fun run() = withSession {
            checkReady()
            check(MNNNetNative.nativeRunSession(netInstance, sessionInstance) == 0) { "Session run failed" }
        }

        /**
         * 使用回调运行推理
         */
        fun runWithCallback(names: Array<String>): Array<Tensor> = withSession {
            checkReady()
            val tensorPtr = LongArray(names.size)
            check(MNNNetNative.nativeRunSessionWithCallback(netInstance, sessionInstance, names, tensorPtr) == 0) {
                "Session callback failed"
            }
            Array(names.size) { i -> Tensor(tensorPtr[i]) }
        }

        /**
         * 获取输入张量
         */
        fun getInput(name: String?): Tensor? = withSession {
            val tensorPtr = MNNNetNative.nativeGetSessionInput(netInstance, sessionInstance, name)
            if (tensorPtr == 0L) {
                Log.e(TAG, "Can't find session input: $name")
                return@withSession null
            }
            Tensor(tensorPtr, isInput = true)
        }

        /**
         * 获取输出张量
         */
        fun getOutput(name: String?): Tensor? = withSession {
            val tensorPtr = MNNNetNative.nativeGetSessionOutput(netInstance, sessionInstance, name)
            if (tensorPtr == 0L) {
                Log.e(TAG, "Can't find session output: $name")
                return@withSession null
            }
            Tensor(tensorPtr)
        }

        /**
         * 从网络实例中释放会话，如果调用了 net.release() 则不需要调用此方法
         */
        fun release() = withSession {
            MNNNetNative.nativeReleaseSession(netInstance, sessionInstance)
            sessionInstance = 0
        }
    }

    /**
     * 创建会话
     */
    @Synchronized
    fun createSession(config: Config? = null): Session? {
        checkValid()

        val actualConfig = config ?: Config()
        val sessionId = MNNNetNative.nativeCreateSession(
            netInstance,
            actualConfig.forwardType,
            actualConfig.numThread,
            actualConfig.saveTensors,
            actualConfig.outputTensors
        )

        if (sessionId == 0L) {
            Log.e(TAG, "Create Session Error")
            return null
        }
        return Session(sessionId)
    }

    private fun checkValid() {
        if (netInstance == 0L) {
            throw RuntimeException("MNNNetInstance native pointer is null, it may has been released")
        }
    }

    /**
     * 释放网络实例
     */
    @Synchronized
    fun release() {
        checkValid()
        MNNNetNative.nativeReleaseNet(netInstance)
        netInstance = 0
    }
}

