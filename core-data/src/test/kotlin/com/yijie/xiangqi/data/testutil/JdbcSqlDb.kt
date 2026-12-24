package com.yijie.xiangqi.data.testutil

import com.yijie.xiangqi.data.db.SqlDb
import com.yijie.xiangqi.data.db.SqlRow
import com.yijie.xiangqi.data.db.SqlType
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

/** 测试用 sqlite-jdbc 实现的 [SqlDb]，按真实类型绑定参数。 */
class JdbcSqlDb(private val conn: Connection) : SqlDb {

    override fun <T> query(sql: String, args: List<Any?>, map: (SqlRow) -> T): List<T> =
        conn.prepareStatement(sql).use { st ->
            args.forEachIndexed { idx, a ->
                val p = idx + 1
                when (a) {
                    null -> st.setNull(p, Types.NULL)
                    is Long -> st.setLong(p, a)
                    is Int -> st.setLong(p, a.toLong())
                    is Short -> st.setLong(p, a.toLong())
                    is Boolean -> st.setLong(p, if (a) 1 else 0)
                    is Double -> st.setDouble(p, a)
                    is Float -> st.setDouble(p, a.toDouble())
                    is ByteArray -> st.setBytes(p, a)
                    else -> st.setString(p, a.toString())
                }
            }
            st.executeQuery().use { rs ->
                val row = Row(rs)
                val out = ArrayList<T>()
                while (rs.next()) out += map(row)
                out
            }
        }

    override fun close() = conn.close()

    private class Row(private val rs: ResultSet) : SqlRow {
        override fun type(i: Int): SqlType = when (val o = rs.getObject(i + 1)) {
            null -> SqlType.NULL
            is Int, is Long, is Short, is Byte -> SqlType.INTEGER
            is Double, is Float -> SqlType.REAL
            is ByteArray -> SqlType.BLOB
            else -> if (o is Number) SqlType.REAL else SqlType.TEXT
        }
        override fun long(i: Int): Long = rs.getLong(i + 1)
        override fun double(i: Int): Double = rs.getDouble(i + 1)
        override fun string(i: Int): String? = rs.getString(i + 1)
        override fun blob(i: Int): ByteArray? = rs.getBytes(i + 1)
    }

    companion object {
        fun open(file: File): JdbcSqlDb = JdbcSqlDb(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}"))

        /** 只读打开（用于正式资产库）。 */
        fun openReadOnly(file: File): JdbcSqlDb =
            JdbcSqlDb(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}", org.sqlite.SQLiteConfig().apply { setReadOnly(true) }.toProperties()))

        fun resource(name: String): File {
            val url = JdbcSqlDb::class.java.classLoader!!.getResource(name) ?: error("missing test resource $name")
            return File(url.toURI())
        }

        /** 把测试资源复制到临时文件再打开（避免意外写入资源目录）。 */
        fun openResourceCopy(name: String): JdbcSqlDb {
            val tmp = Files.createTempFile("yijie-", "-$name").toFile().apply { deleteOnExit() }
            resource(name).copyTo(tmp, overwrite = true)
            return open(tmp)
        }

        /** 执行任意 SQL（构造测试数据库）。 */
        fun exec(file: File, vararg sql: String) {
            DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
                c.createStatement().use { st -> sql.forEach { st.execute(it) } }
            }
        }
    }
}
