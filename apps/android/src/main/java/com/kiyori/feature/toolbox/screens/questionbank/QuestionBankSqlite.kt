package com.kiyori.feature.toolbox.screens.questionbank

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import java.io.Closeable
import java.io.File

/**
 * 轻量 SQLite 连接抽象：Android 运行时委托系统 [SQLiteDatabase]，JVM 单元测试可注入 sqlite-jdbc，
 * 支持预编译语句复用（[QbStatement]），让批量导入、后台 FTS4 构建、四模式刷题、
 * 外部 catalog.sqlite3 原子迁移与 ATTACH 合并在 Android 与 JVM 侧均具备原生级性能。
 */
interface QbCursor : Closeable {
    fun moveToNext(): Boolean
    fun getString(index: Int): String?
    fun getLong(index: Int): Long
    fun getInt(index: Int): Int
    fun getDouble(index: Int): Double
    fun getBlob(index: Int): ByteArray?
    fun isNull(index: Int): Boolean
    fun getColumnIndex(name: String): Int
}

/** 预编译 SQL 语句（参数下标为 1-based，与 SQLiteStatement / JDBC PreparedStatement 一致）。 */
interface QbStatement : Closeable {
    fun bindNull(index: Int)
    fun bindLong(index: Int, value: Long)
    fun bindDouble(index: Int, value: Double)
    fun bindString(index: Int, value: String)
    fun bindBlob(index: Int, value: ByteArray)
    fun clearBindings()
    fun execute()
    fun executeInsert(): Long
}

interface QbConnection : Closeable {
    fun execSQL(sql: String, bindArgs: Array<Any?> = emptyArray())
    fun rawQuery(sql: String, selectionArgs: Array<String> = emptyArray()): QbCursor
    fun compileStatement(sql: String): QbStatement
    fun <T> inTransaction(block: () -> T): T
}

interface QbSqliteDriver {
    fun openReadWrite(file: File): QbConnection
    fun openReadOnly(file: File): QbConnection
}

object AndroidQbSqliteDriver : QbSqliteDriver {
    override fun openReadWrite(file: File): QbConnection {
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        return AndroidQbConnection(db)
    }

    override fun openReadOnly(file: File): QbConnection {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return AndroidQbConnection(db)
    }

    private class AndroidQbConnection(private val db: SQLiteDatabase) : QbConnection {
        override fun execSQL(sql: String, bindArgs: Array<Any?>) {
            if (bindArgs.isEmpty()) {
                db.execSQL(sql)
            } else {
                db.execSQL(sql, bindArgs)
            }
        }

        override fun rawQuery(sql: String, selectionArgs: Array<String>): QbCursor =
            AndroidQbCursor(db.rawQuery(sql, selectionArgs))

        override fun compileStatement(sql: String): QbStatement =
            AndroidQbStatement(db.compileStatement(sql))

        override fun <T> inTransaction(block: () -> T): T {
            db.beginTransaction()
            try {
                val result = block()
                db.setTransactionSuccessful()
                return result
            } finally {
                db.endTransaction()
            }
        }

        override fun close() {
            if (db.isOpen) db.close()
        }
    }

    private class AndroidQbStatement(private val stmt: SQLiteStatement) : QbStatement {
        override fun bindNull(index: Int) = stmt.bindNull(index)
        override fun bindLong(index: Int, value: Long) = stmt.bindLong(index, value)
        override fun bindDouble(index: Int, value: Double) = stmt.bindDouble(index, value)
        override fun bindString(index: Int, value: String) = stmt.bindString(index, value)
        override fun bindBlob(index: Int, value: ByteArray) = stmt.bindBlob(index, value)
        override fun clearBindings() = stmt.clearBindings()
        override fun execute() = stmt.execute()
        override fun executeInsert(): Long = stmt.executeInsert()
        override fun close() = stmt.close()
    }

    private class AndroidQbCursor(private val cursor: Cursor) : QbCursor {
        override fun moveToNext(): Boolean = cursor.moveToNext()
        override fun getString(index: Int): String? = if (cursor.isNull(index)) null else cursor.getString(index)
        override fun getLong(index: Int): Long = cursor.getLong(index)
        override fun getInt(index: Int): Int = cursor.getInt(index)
        override fun getDouble(index: Int): Double = cursor.getDouble(index)
        override fun getBlob(index: Int): ByteArray? = if (cursor.isNull(index)) null else cursor.getBlob(index)
        override fun isNull(index: Int): Boolean = cursor.isNull(index)
        override fun getColumnIndex(name: String): Int = cursor.getColumnIndex(name)
        override fun close() = cursor.close()
    }
}

internal fun QbStatement.bindNullableString(index: Int, value: String?) {
    if (value == null) bindNull(index) else bindString(index, value)
}

internal fun QbStatement.bindNullableLong(index: Int, value: Long?) {
    if (value == null) bindNull(index) else bindLong(index, value)
}

internal fun QbConnection.queryLong(sql: String, vararg args: String, default: Long = 0L): Long =
    rawQuery(sql, arrayOf(*args)).use { c -> if (c.moveToNext() && !c.isNull(0)) c.getLong(0) else default }

internal fun QbConnection.queryString(sql: String, vararg args: String): String? =
    rawQuery(sql, arrayOf(*args)).use { c -> if (c.moveToNext()) c.getString(0) else null }

internal fun QbConnection.hasTable(tableName: String): Boolean =
    queryLong("SELECT COUNT(*) FROM sqlite_master WHERE type IN ('table','view') AND name = ?", tableName) > 0L
