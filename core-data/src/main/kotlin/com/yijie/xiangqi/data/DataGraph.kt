package com.yijie.xiangqi.data

import android.content.Context
import com.yijie.xiangqi.data.cloud.ChessDbClient
import com.yijie.xiangqi.data.coach.ByokCoach
import com.yijie.xiangqi.data.db.AndroidSqlDb
import com.yijie.xiangqi.data.download.PackDownloader
import com.yijie.xiangqi.data.download.PackValidator
import com.yijie.xiangqi.data.engine.EngineBackend
import com.yijie.xiangqi.data.engine.EngineService
import com.yijie.xiangqi.data.engine.MoveAdvisor
import com.yijie.xiangqi.data.importer.Importers
import com.yijie.xiangqi.data.importer.ShareLinkFetcher
import com.yijie.xiangqi.data.knowledge.KnowledgeBase
import com.yijie.xiangqi.data.knowledge.KnowledgeInstaller
import com.yijie.xiangqi.data.settings.SettingsRepository
import com.yijie.xiangqi.data.user.BackupRepository
import com.yijie.xiangqi.data.user.LibraryRepository
import com.yijie.xiangqi.data.user.MasteryRepository
import com.yijie.xiangqi.data.user.SparProgressRepository
import com.yijie.xiangqi.data.user.TrainingRepository
import com.yijie.xiangqi.data.user.UserDatabase
import com.yijie.xiangqi.engine.android.PikafishManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File

/**
 * 数据层依赖容器（应用级单例，全部懒加载）。App 中：
 * ```
 * val graph = DataGraph.get(context)
 * val kb = graph.knowledge()          // suspend，首次会安装资产数据库
 * graph.training.dueQueue(...)
 * ```
 * 所有成员线程安全；不会在构造时做任何 IO。
 */
class DataGraph private constructor(context: Context) {
    private val app: Context = context.applicationContext

    /** 应用级协程作用域（设置跟随、后台安装等）。 */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val http: OkHttpClient by lazy { OkHttpClient() }

    val knowledgeInstaller: KnowledgeInstaller by lazy { KnowledgeInstaller(app) }

    /** 打开（必要时先安装）只读知识库。务必在协程中调用。 */
    suspend fun knowledge(): KnowledgeBase = knowledgeInstaller.open()

    val userDb: UserDatabase by lazy { UserDatabase.build(app) }

    val settings: SettingsRepository by lazy { SettingsRepository.create(app) }
    val progress: SparProgressRepository by lazy { SparProgressRepository(app) }

    val training: TrainingRepository by lazy { TrainingRepository(userDb, ::knowledge) }
    val mastery: MasteryRepository by lazy { MasteryRepository(userDb, ::knowledge) }
    val library: LibraryRepository by lazy { LibraryRepository(userDb) }
    val backup: BackupRepository by lazy { BackupRepository(userDb, settings, progress) }

    val pikafish: PikafishManager by lazy { PikafishManager.get(app) }

    val engine: EngineService by lazy {
        EngineService(EngineBackend.of(pikafish), settings.engine, scope).also { svc ->
            // ProcessLifecycleOwner 只能在主线程注册观察者
            scope.launch(Dispatchers.Main) {
                androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(svc)
            }
        }
    }

    val cloud: ChessDbClient by lazy { ChessDbClient(http) }

    val advisor: MoveAdvisor by lazy { MoveAdvisor(cloud, engine) { settings.current().cloudEnabled } }

    val coach: ByokCoach by lazy {
        ByokCoach(
            http,
            config = { settings.current().byok },
            tone = { settings.current().coachTone },
            rank = { settings.current().trainingRank },
            proMode = { settings.current().proMode },
        )
    }

    val packs: PackDownloader by lazy {
        PackDownloader(
            client = http,
            packsDir = File(app.filesDir, "packs"),
            nnueValidator = PackValidator { f -> pikafish.validateNnue(f).map { "${it.name}（${f.name}）" } },
        )
    }

    val importers: Importers by lazy {
        Importers(openSqlite = { AndroidSqlDb.openReadOnly(it) }, tempDir = File(app.cacheDir, "import").apply { mkdirs() })
    }

    val shareLinkFetcher: ShareLinkFetcher by lazy { ShareLinkFetcher(http) }

    companion object {
        @Volatile private var instance: DataGraph? = null

        fun get(context: Context): DataGraph =
            instance ?: synchronized(this) { instance ?: DataGraph(context).also { instance = it } }
    }
}
