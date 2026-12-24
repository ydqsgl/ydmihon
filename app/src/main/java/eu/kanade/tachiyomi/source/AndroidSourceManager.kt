package eu.kanade.tachiyomi.source

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.zh.cavporn.Cavporn
import eu.kanade.tachiyomi.extension.zh.avbebe.Avbebe
import eu.kanade.tachiyomi.extension.zh.crdjai.Crdjai
import eu.kanade.tachiyomi.extension.zh.dongman91.Dongman91
import eu.kanade.tachiyomi.extension.zh.duanju.Duanju
import eu.kanade.tachiyomi.extension.zh.huangdou.Huangdou
import eu.kanade.tachiyomi.extension.zh.yeshe.Yeshe
import eu.kanade.tachiyomi.extension.zh.ignitedrama.Ignitedrama
import eu.kanade.tachiyomi.extension.zh.cg57.Cg57
import eu.kanade.tachiyomi.extension.zh.chengguo.Chengguo
import eu.kanade.tachiyomi.extension.zh.chigua.Chigua
import eu.kanade.tachiyomi.extension.zh.hsck.Hsck
import eu.kanade.tachiyomi.extension.zh.huangvideo.HuangVideo
import eu.kanade.tachiyomi.extension.zh.kanav.Kanav
import eu.kanade.tachiyomi.extension.zh.kanliao.Kanliao
import eu.kanade.tachiyomi.extension.zh.koreanporn.KoreanPornMovie
import eu.kanade.tachiyomi.extension.zh.pornhub.Pornhub
import eu.kanade.tachiyomi.extension.zh.missbby.MissBby
import eu.kanade.tachiyomi.extension.zh.mrds.Mrds
import eu.kanade.tachiyomi.extension.zh.pinse91.Pinse91
import eu.kanade.tachiyomi.extension.zh.av01.Av01
import eu.kanade.tachiyomi.extension.zh.porn91.Porn91
import eu.kanade.tachiyomi.extension.zh.porna91.Porna91
import eu.kanade.tachiyomi.extension.zh.sexkbj.Sexkbj
import eu.kanade.tachiyomi.extension.zh.siwa.Siwa
import eu.kanade.tachiyomi.extension.zh.rou.Rou
import eu.kanade.tachiyomi.extension.zh.taiav.Taiav
import eu.kanade.tachiyomi.extension.zh.ttrgw.Ttrgw
import eu.kanade.tachiyomi.extension.zh.tangxin.Tangxin
import eu.kanade.tachiyomi.extension.zh.tt123av.Tt123Av
import eu.kanade.tachiyomi.extension.zh.xxcosplay.Xxcosplay
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import logcat.LogPriority
import logcat.logcat
import mihon.core.metro.AppCoroutineScope
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalSource
import java.util.concurrent.ConcurrentHashMap

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class AndroidSourceManager(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val extensionManager: ExtensionManager,
    private val sourceRepository: StubSourceRepository,
    private val localSource: LocalSource,
    private val downloadManager: Lazy<DownloadManager>,
) : SourceManager {

    /**
     * Null until the extensions have loaded, so that nothing observes the empty seed value.
     */
    private val sourcesMapFlow = MutableStateFlow<Map<Long, Source>?>(null)

    private val stubSourcesMap = ConcurrentHashMap<Long, StubSource>()

    override val sources: Flow<List<Source>> = sourcesMapFlow
        .filterNotNull()
        .map { it.values.toList() }

    init {
        scope.launch {
            extensionManager.loadedExtensionsFlow
                .collectLatest { extensions ->
                    val mutableMap = ConcurrentHashMap<Long, Source>(
                        mapOf(LocalSource.ID to localSource),
                    )
                    // Register built-in sources (今日看料, 51吃瓜, 每日大赛)
                    listOf<HttpSource>(
                        Kanliao(),
                        Chigua(),
                        Mrds(),
                        Hsck(),
                        Rou(),
                        Cavporn(),
                        Taiav(),
                        HuangVideo(),
                        Tangxin(),
                        Xxcosplay(),
                        KoreanPornMovie(),
                        Ttrgw(),
                        Kanav(),
                        MissBby(),
                        Tt123Av(),
                        Pornhub(),
                        Porn91(),
                        Porna91(),
                        Pinse91(),
                        Siwa(),
                        Sexkbj(),
                        Cg57(),
                        Chengguo(),
                        Avbebe(),
                        Crdjai(),
                        Dongman91(),
                        Duanju(),
                        Av01(),
                        Huangdou(),
                        Yeshe(),
                        Ignitedrama(),
                    ).forEach { source ->
                        try {
                            mutableMap[source.id] = source
                            registerStubSource(StubSource.from(source))
                        } catch (e: Exception) {
                            logcat(LogPriority.ERROR) {
                                "Failed to register built-in source ${source.name}: ${e.message}"
                            }
                        }
                    }
                    extensions.forEach { extension ->
                        extension.sources.forEach {
                            mutableMap[it.id] = it
                            registerStubSource(StubSource.from(it))
                        }
                    }
                    sourcesMapFlow.value = mutableMap
                }
        }

        scope.launch {
            sourceRepository.subscribeAll()
                .collectLatest { sources ->
                    sources.forEach {
                        stubSourcesMap[it.id] = it
                    }
                }
        }
    }

    /**
     * Awaits the extensions to have loaded before returning the sources.
     */
    private suspend fun sourcesMap(): Map<Long, Source> = sourcesMapFlow.filterNotNull().first()

    override suspend fun get(sourceKey: Long): Source? {
        return sourcesMap()[sourceKey]
    }

    override suspend fun getOrStub(sourceKey: Long): Source {
        return sourcesMap()[sourceKey] ?: stubSourcesMap.getOrPut(sourceKey) {
            createStubSource(sourceKey)
        }
    }

    override suspend fun getAll(): List<Source> {
        return sourcesMap().values.toList()
    }

    override suspend fun getOnlineSources(): List<HttpSource> {
        return sourcesMap().values.filterIsInstance<HttpSource>()
    }

    override suspend fun getStubSources(): List<StubSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private fun registerStubSource(source: StubSource) {
        scope.launch {
            val dbSource = sourceRepository.getStubSource(source.id)
            if (dbSource == source) return@launch
            sourceRepository.upsertStubSource(source.id, source.lang, source.name)
            if (dbSource != null) {
                downloadManager.value.renameSource(dbSource, source)
            }
        }
    }

    private suspend fun createStubSource(id: Long): StubSource {
        sourceRepository.getStubSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubSource(id = id, lang = "", name = "")
    }
}
