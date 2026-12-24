package com.yijie.xiangqi.training

import com.yijie.xiangqi.engine.HostEngine
import com.yijie.xiangqi.engine.UciEngine
import kotlinx.coroutines.runBlocking

/** 测试共用的宿主机 Pikafish（真实引擎，无 Mock）。 */
object TestEngine {
    val engine: UciEngine by lazy {
        val e = HostEngine.create()
        runBlocking { e.start(HostEngine.defaultOptions(threads = 4, hashMb = 128)) }
        Runtime.getRuntime().addShutdownHook(Thread { e.close() })
        e
    }
    val searcher: Searcher by lazy { engine.asSearcher() }
}
