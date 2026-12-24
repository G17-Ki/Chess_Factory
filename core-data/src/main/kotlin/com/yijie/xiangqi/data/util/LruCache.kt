package com.yijie.xiangqi.data.util

/** 线程安全的 LRU 缓存（纯 JVM，便于单元测试；Android 的 LruCache 无法在 JVM 测试中使用）。 */
class LruCache<K, V>(private val maxSize: Int) {
    init { require(maxSize > 0) }

    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
    }

    var hits: Long = 0
        private set
    var misses: Long = 0
        private set

    @Synchronized
    operator fun get(key: K): V? = map[key].also { if (it != null || map.containsKey(key)) hits++ else misses++ }

    @Synchronized
    fun containsKey(key: K): Boolean = map.containsKey(key)

    @Synchronized
    fun put(key: K, value: V) { map[key] = value }

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun clear() = map.clear()

    /** 命中返回缓存；否则调用 [load] 并缓存。需要缓存“不存在”时，让 V 为包装类型（如 List 或 Optional）。 */
    inline fun getOrPut(key: K, load: () -> V): V {
        get(key)?.let { return it }
        val v = load()
        put(key, v)
        return v
    }
}
