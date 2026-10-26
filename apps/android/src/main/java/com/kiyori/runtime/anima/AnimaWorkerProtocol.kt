package com.kiyori.runtime.anima

internal object AnimaWorkerProtocol {
    const val START = "com.kiyori.anima.START"
    const val CANCEL = "com.kiyori.anima.CANCEL"
    const val STATUS = 1
    const val CLIENT = "client"
    const val ID = "request_id"
    const val PHASE = "phase"
    const val COMPLETED = "completed"
    const val TOTAL = "total"
    const val RESULT = "result_id"
    const val ERROR = "error_code"
    const val FAILURE_PHASE = "failure_phase"
    const val FAILURE_DETAIL = "failure_detail"
    const val TERMINAL = "terminal"
    const val OUTPUT_DIRECTORY = "output_directory"
    const val OUTPUT_SAVED = "output_saved"
    const val OUTPUT_ERROR = "output_error"
}
