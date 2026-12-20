package com.kiyori.feature.documents

/** 键盘输入记录单段差异，批量替换记录多个稀疏片段，共享一个撤销与重做栈。 */
internal class DocumentTextEdit(private val batch: DocumentEditBatch) {
    val length: Long get() = batch.weight()

    fun apply(text: String, reverse: Boolean): String = batch.apply(text, reverse) {}

    companion object {
        fun between(before: String, after: String): DocumentTextEdit =
            DocumentTextEdit(DocumentEditBatch.between(before, after))
    }
}
