package com.yijie.xiangqi.training

import com.yijie.xiangqi.engine.UciEngine

/** 将任意 UCI 引擎包装为 [Searcher]。 */
fun UciEngine.asSearcher(): Searcher = Searcher { fen, limit, multiPv -> search(fen, emptyList(), limit, multiPv) }
