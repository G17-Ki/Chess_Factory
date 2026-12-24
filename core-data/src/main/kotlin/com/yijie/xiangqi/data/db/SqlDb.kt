package com.yijie.xiangqi.data.db

import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File

/** 列的存储类型（SQLite 动态类型）。 */
enum class SqlType { NULL, INTEGER, REAL, TEXT, BLOB }

/** 结果集中的当前行。列下标从 0 开始。 */
interface SqlRow {
    fun type(i: Int): SqlType
    fun isNull(i: Int): Boolean = type(i) == SqlType.NULL
    fun long(i: Int): Long
    fun int(i: Int): Int = long(i).toInt()
    fun double(i: Int): Double
    fun string(i: Int): String?
    fun blob(i: Int): ByteArray?

    fun longOrNull(i: Int): Long? = if (isNull(i)) null else long(i)
    fun intOrNull(i: Int): Int? = if (isNull(i)) null else int(i)
    fun doubleOrNull(i: Int): Double? = if (isNull(i)) null else double(i)
}

/**
 * 极薄的只读 SQL 抽象：Android 端由 [AndroidSqlDb] 实现，JVM 单元测试使用 sqlite-jdbc 实现。
 * 参数支持 Long/Int/Double/String/ByteArray/null，按真实类型绑定（避免字符串比较整数键）。
 */
interface SqlDb : Closeable {
    fun <T> query(sql: String, args: List<Any?> = emptyList(), map: (SqlRow) -> T): List<T>

    fun <T> queryOne(sql: String, args: List<Any?> = emptyList(), map: (SqlRow) -> T): T? =
        query("$sql LIMIT 1", args, map).firstOrNull()

    /** 逐行回调（大表流式读取，不在内存中累积）。 */
    fun forEach(sql: String, args: List<Any?> = emptyList(), block: (SqlRow) -> Unit) {
        query(sql, args) { block(it) }
    }

    fun tables(): Set<String> =
        query("SELECT name FROM sqlite_master WHERE type='table'") { it.string(0)!! }.toSet()

    fun columns(table: String): Set<String> =
        query("PRAGMA table_info(\"${table.replace("\"", "")}\")") { it.string(1)!!.lowercase() }.toSet()
}

/** Android [SQLiteDatabase] 实现。通过 CursorFactory 按类型绑定参数。 */
class AndroidSqlDb(private val db: SQLiteDatabase) : SqlDb {

    override fun <T> query(sql: String, args: List<Any?>, map: (SqlRow) -> T): List<T> {
        val factory = SQLiteDatabase.CursorFactory { _, driver, editTable, q ->
            args.forEachIndexed { idx, a ->
                val pos = idx + 1
                when (a) {
                    null -> q.bindNull(pos)
                    is Long -> q.bindLong(pos, a)
                    is Int -> q.bindLong(pos, a.toLong())
                    is Short -> q.bindLong(pos, a.toLong())
                    is Boolean -> q.bindLong(pos, if (a) 1 else 0)
                    is Double -> q.bindDouble(pos, a)
                    is Float -> q.bindDouble(pos, a.toDouble())
                    is ByteArray -> q.bindBlob(pos, a)
                    else -> q.bindString(pos, a.toString())
                }
            }
            SQLiteCursor(driver, editTable, q)
        }
        val cursor = db.rawQueryWithFactory(factory, sql, null, "")
        return cursor.use { c ->
            val row = CursorRow(c)
            val out = ArrayList<T>(c.count.coerceAtLeast(0))
            while (c.moveToNext()) out += map(row)
            out
        }
    }

    override fun close() = db.close()

    private class CursorRow(private val c: Cursor) : SqlRow {
        override fun type(i: Int): SqlType = when (c.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> SqlType.NULL
            Cursor.FIELD_TYPE_INTEGER -> SqlType.INTEGER
            Cursor.FIELD_TYPE_FLOAT -> SqlType.REAL
            Cursor.FIELD_TYPE_BLOB -> SqlType.BLOB
            else -> SqlType.TEXT
        }
        override fun long(i: Int): Long = c.getLong(i)
        override fun double(i: Int): Double = c.getDouble(i)
        override fun string(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
        override fun blob(i: Int): ByteArray? = if (c.isNull(i)) null else c.getBlob(i)
    }

    companion object {
        /** 只读打开外部 SQLite 文件（知识库、OBK 开局库）。 */
        fun openReadOnly(file: File): AndroidSqlDb = AndroidSqlDb(
            SQLiteDatabase.openDatabase(
                file.absolutePath, null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ),
        )
    }
}
