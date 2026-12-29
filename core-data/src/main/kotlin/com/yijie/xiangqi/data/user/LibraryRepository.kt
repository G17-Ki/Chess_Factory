package com.yijie.xiangqi.data.user

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.game.GameTree
import com.yijie.xiangqi.core.game.Pgn
import com.yijie.xiangqi.data.importer.ObkBook
import kotlinx.coroutines.flow.Flow

/**
 * 用户资料库：对局（含导入）、开局库（含 OBK）、武器库。
 */
class LibraryRepository(
    private val games: UserGameDao,
    private val repertoire: RepertoireDao,
    private val weapons: WeaponDao,
    private val tx: Transactor,
    private val clock: DayClock = DayClock(),
) {
    constructor(db: UserDatabase, clock: DayClock = DayClock()) :
        this(db.games(), db.repertoire(), db.weapons(), Transactor.of(db), clock)

    // ------------------------------------------------------------ 对局

    fun observeGames(): Flow<List<UserGameEntity>> = games.observeAll()
    fun observeGame(id: Long): Flow<UserGameEntity?> = games.observe(id)
    suspend fun game(id: Long): UserGameEntity? = games.get(id)
    suspend fun deleteGame(id: Long) = games.delete(id)

    /** 保存导入的棋谱（主线 + 完整 PGN 保留变着与注释）。返回新 id 列表。 */
    suspend fun saveImportedGames(trees: List<GameTree>, source: String = "import"): List<Long> {
        val now = clock.now()
        val rows = trees.mapIndexed { i, t -> fromTree(t, source, now + i) }
        return games.insertAll(rows)
    }

    // ------------------------------------------------------------ 开局库

    fun observeRepertoire(): Flow<List<RepertoireEntity>> = repertoire.observeAll()
    fun observeRepertoire(side: Side): Flow<List<RepertoireEntity>> = repertoire.observeBySide(sideValue(side))
    fun observeBooks(): Flow<List<String>> = repertoire.observeBooks()
    suspend fun movesAt(pos: Position): List<RepertoireMoveEntity> = repertoire.movesAt(pos.canonicalKey)
    suspend fun allRepertoireMoves(): List<RepertoireMoveEntity> = repertoire.listAllMoves()
    suspend fun recentPersonalGames(limit: Int = 20): List<UserGameEntity> =
        games.recentPersonalGames(PersonalGameSources.LIST, limit)
    suspend fun deleteLine(id: Long) = repertoire.delete(id)

    suspend fun updateNotes(id: Long, notes: String) {
        val l = repertoire.get(id) ?: return
        repertoire.update(l.copy(notes = notes, updatedAt = clock.now()))
    }

    /**
     * 保存 OBK 开局库：每条着法以规范朝向写入 repertoire_moves（可与知识库 DAG 合并查询），
     * 权重最高的 [topLines] 条变化写入开局库（用户执 [side]）。
     * @return 写入的开局线数
     */
    suspend fun saveBook(book: ObkBook, name: String, side: Side, topLines: Int = 200): Int {
        val now = clock.now()
        val moves = book.edges.map { e ->
            val pos = Fen.parse(e.fen, strict = false)
            val canonical = pos.isCanonical
            val cPos = if (canonical) pos else pos.mirrored()
            val cMove = if (canonical) e.move else e.move.mirror()
            val next = cPos.copy().also { it.makeMove(cMove) }
            RepertoireMoveEntity(
                book = name, positionKey = cPos.canonicalKey, fen = Fen.format(cPos), move = cMove.uci,
                toKey = next.canonicalKey, score = e.score, win = e.win, draw = e.draw, loss = e.lost, memo = e.memo,
            )
        }
        val lines = book.lines.sortedByDescending { it.weight }.take(topLines).mapIndexed { i, l ->
            RepertoireEntity(
                name = "$name #${i + 1}：${l.chinese.take(4).joinToString(" ")}",
                side = sideValue(side), startFen = book.startFen, moves = l.moves.joinToString(" ") { it.uci },
                chinese = l.chinese.joinToString(" "), source = "obk", sourceRef = "$name:${l.moves.joinToString("") { it.uci }}",
                createdAt = now, updatedAt = now,
            )
        }
        return tx.run {
            repertoire.upsertMoves(moves)
            repertoire.insertAll(lines).count { it > 0 }
        }
    }

    suspend fun deleteBook(name: String) = repertoire.deleteBook(name)

    // ------------------------------------------------------------ 武器库

    fun observeWeapons(): Flow<List<WeaponEntity>> = weapons.observeAll()
    suspend fun weaponsAt(pos: Position): List<WeaponEntity> = weapons.at(pos.canonicalKey)
    suspend fun deleteWeapon(id: Long) = weapons.delete(id)

    /** 收藏一着为武器（须在该局面合法）。 */
    suspend fun saveWeapon(
        fen: String, move: Move, note: String = "", score: Int? = null, cloudRank: Int? = null, winrate: Double? = null, source: String = "chessdb",
    ): Long {
        val pos = Fen.parse(fen, strict = false)
        require(pos.isLegal(move)) { "着法 ${move.uci} 在该局面不合法" }
        return weapons.upsert(
            WeaponEntity(
                fen = Fen.format(pos), positionKey = pos.canonicalKey, move = move.uci, chinese = Notation.toChinese(pos, move),
                note = note, score = score, cloudRank = cloudRank, winrate = winrate, source = source, createdAt = clock.now(),
            ),
        )
    }

    companion object {
        fun fromTree(t: GameTree, source: String, playedAt: Long): UserGameEntity {
            val h = t.headers
            val red = h["Red"].orEmpty()
            val black = h["Black"].orEmpty()
            val title = h["Event"]?.takeIf { it.isNotBlank() }
                ?: if (red.isNotBlank() || black.isNotBlank()) "$red 对 $black" else "导入棋谱"
            return UserGameEntity(
                title = title, red = red, black = black, result = t.result,
                startFen = t.root.fen, moves = t.mainlineMoves().joinToString(" ") { it.uci },
                pgn = Pgn.write(t, Pgn.MoveFormat.ICCS), source = source, playedAt = playedAt,
            )
        }
    }
}
