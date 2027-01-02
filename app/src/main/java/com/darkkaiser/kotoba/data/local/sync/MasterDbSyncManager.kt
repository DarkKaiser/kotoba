package com.darkkaiser.kotoba.data.local.sync

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.withTransaction
import com.darkkaiser.kotoba.data.local.KotobaDatabase
import com.darkkaiser.kotoba.data.local.entity.HanjaEntity
import com.darkkaiser.kotoba.data.local.entity.UserStudyStateEntity
import com.darkkaiser.kotoba.data.local.entity.WordEntity
import com.darkkaiser.kotoba.data.local.entity.WordExampleEntity
import com.darkkaiser.kotoba.data.preferences.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class MasterMetaInfo(
    val version: Int = 1,
    val schemaVersion: Int = 1,
    val builtAt: String = "",
    val wordCount: Int = 0,
    val exampleCount: Int = 0,
    val hanjaCount: Int = 0,
    val sha256: String = ""
)

data class SeedWordRecord(
    val masterId: String,
    val expression: String,
    val reading: String,
    val meaning: String,
    val jlptLevel: String,
    val posCodes: String,
    val pitchHint: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class SeedExampleRecord(
    val exampleId: String,
    val masterId: String,
    val sentenceRuby: String,
    val translation: String,
    val sortOrder: Int
)

data class MasterSyncResult(
    val synced: Boolean,
    val isInitialLoad: Boolean,
    val version: Int,
    val addedWords: Int,
    val updatedWords: Int,
    val deactivatedWords: Int
)

sealed interface RemoteSyncResult {
    data class Updated(
        val syncResult: MasterSyncResult,
        val meta: MasterMetaInfo
    ) : RemoteSyncResult

    data class AlreadyUpToDate(val currentVersion: Int) : RemoteSyncResult
    data class IncompatibleSchema(val requiredSchemaVersion: Int) : RemoteSyncResult
    data object IntegrityMismatch : RemoteSyncResult
    data class NetworkError(val reason: String) : RemoteSyncResult
}

enum class RemoteUpdateDecision {
    PROCEED,
    ALREADY_UP_TO_DATE,
    INCOMPATIBLE_SCHEMA
}

/**
 * 원격 마스터 DB 업데이트 판단 및 SHA-256 검증 유틸리티 (단위 테스트 가능).
 */
object RemoteDbUpdatePolicy {
    const val SUPPORTED_SCHEMA_VERSION = 1

    fun evaluate(
        currentAppliedVersion: Int,
        remoteMeta: MasterMetaInfo,
        supportedSchemaVersion: Int = SUPPORTED_SCHEMA_VERSION
    ): RemoteUpdateDecision {
        if (remoteMeta.schemaVersion > supportedSchemaVersion) {
            return RemoteUpdateDecision.INCOMPATIBLE_SCHEMA
        }
        if (remoteMeta.version <= currentAppliedVersion) {
            return RemoteUpdateDecision.ALREADY_UP_TO_DATE
        }
        return RemoteUpdateDecision.PROCEED
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifySha256(file: File, expectedHex: String): Boolean {
        if (expectedHex.isBlank() || !file.exists()) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        val actual = md.digest().joinToString("") { "%02x".format(it) }
        return actual.equals(expectedHex.trim(), ignoreCase = true)
    }
}

/**
 * 마스터 DB 증분 병합(Upsert) 순수 계획 계산기 (단위 테스트 가능).
 * 기존 Room DB의 사용자 등록 단어(USER), 학습 상태, 단어장을 건드리지 않고
 * MASTER 레코드만 안전하게 갱신할 diff를 산출합니다.
 */
object MasterDbMergePlanner {
    data class MergePlan(
        val toInsert: List<SeedWordRecord>,
        val toUpdate: List<Pair<WordEntity, SeedWordRecord>>,
        val toDeactivateMasterIds: List<String>
    )

    fun plan(
        existingMasterWords: List<WordEntity>,
        incomingSeedWords: List<SeedWordRecord>
    ): MergePlan {
        val existingByMasterId = existingMasterWords
            .filter { !it.masterId.isNullOrBlank() }
            .associateBy { it.masterId!! }

        val incomingIds = HashSet<String>(incomingSeedWords.size)
        val toInsert = mutableListOf<SeedWordRecord>()
        val toUpdate = mutableListOf<Pair<WordEntity, SeedWordRecord>>()

        for (seed in incomingSeedWords) {
            incomingIds += seed.masterId
            val existing = existingByMasterId[seed.masterId]
            if (existing == null) {
                toInsert += seed
            } else {
                val changed = existing.expression != seed.expression ||
                    existing.reading != seed.reading ||
                    existing.meaning != seed.meaning ||
                    existing.jlptLevel != seed.jlptLevel ||
                    existing.posCodes != seed.posCodes ||
                    existing.pitchHint != seed.pitchHint ||
                    !existing.isActive
                if (changed) {
                    toUpdate += existing to seed
                }
            }
        }

        val toDeactivate = existingMasterWords
            .filter { it.isActive && !it.masterId.isNullOrBlank() && it.masterId !in incomingIds }
            .map { it.masterId!! }

        return MergePlan(toInsert, toUpdate, toDeactivate)
    }
}

@Singleton
class MasterDbSyncManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: KotobaDatabase,
    private val prefsRepo: UserPreferencesRepository
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val syncMutex = Mutex()

    fun readBundledMeta(): MasterMetaInfo {
        val raw = context.assets.open(ASSET_META_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return json.decodeFromString(MasterMetaInfo.serializer(), raw)
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun syncIfNeeded(): MasterSyncResult = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            val meta = readBundledMeta()
            val prefs = prefsRepo.getSnapshot()
            val existingMasterCount = database.wordDao().countActiveMasterWords()
            val isInitialLoad = prefs.appliedMasterVersion == 0 || existingMasterCount == 0

            if (!isInitialLoad && prefs.appliedMasterVersion >= meta.version) {
                return@withContext MasterSyncResult(
                    synced = false,
                    isInitialLoad = false,
                    version = prefs.appliedMasterVersion,
                    addedWords = 0,
                    updatedWords = 0,
                    deactivatedWords = 0
                )
            }

            val tempSeedFile = File(context.cacheDir, "kotoba_master_seed_tmp.db")
            try {
                context.assets.open(ASSET_DB_NAME).use { input ->
                    tempSeedFile.outputStream().use { output -> input.copyTo(output) }
                }
                mergeFromSeedFile(tempSeedFile, meta.version, isInitialLoad)
            } finally {
                if (tempSeedFile.exists()) tempSeedFile.delete()
            }
        }
    }

    /**
     * 원격 호스팅(GitHub Pages)의 최신 마스터 DB 메타를 확인하고,
     * 새 버전이 있으면 다운로드 + SHA-256 무결성 검증 후 증분 병합합니다.
     * 오프라인 또는 서버 오류 시 예외를 던지지 않고 [RemoteSyncResult.NetworkError]를 반환합니다.
     */
    suspend fun syncFromRemoteIfNeeded(
        baseUrl: String = REMOTE_DB_BASE_URL,
        metaTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        onDownloadStart: ((MasterMetaInfo) -> Unit)? = null
    ): RemoteSyncResult = syncMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!isNetworkAvailable()) {
                return@withContext RemoteSyncResult.NetworkError("오프라인 상태")
            }

            val prefs = prefsRepo.getSnapshot()
            val currentVersion = prefs.appliedMasterVersion
            val normalizedBase = baseUrl.trimEnd('/')

            val remoteMeta = try {
                val metaRaw = downloadText("$normalizedBase/$ASSET_META_NAME", metaTimeoutMs, metaTimeoutMs)
                json.decodeFromString(MasterMetaInfo.serializer(), metaRaw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext RemoteSyncResult.NetworkError(e.message ?: "메타 정보 조회 실패")
            }

            when (RemoteDbUpdatePolicy.evaluate(currentVersion, remoteMeta)) {
                RemoteUpdateDecision.INCOMPATIBLE_SCHEMA -> {
                    return@withContext RemoteSyncResult.IncompatibleSchema(remoteMeta.schemaVersion)
                }
                RemoteUpdateDecision.ALREADY_UP_TO_DATE -> {
                    return@withContext RemoteSyncResult.AlreadyUpToDate(currentVersion)
                }
                RemoteUpdateDecision.PROCEED -> Unit
            }

            onDownloadStart?.invoke(remoteMeta)

            val tempRemoteFile = File(context.cacheDir, "kotoba_master_remote_tmp.db")
            try {
                downloadToFile("$normalizedBase/$ASSET_DB_NAME", tempRemoteFile)

                if (!RemoteDbUpdatePolicy.verifySha256(tempRemoteFile, remoteMeta.sha256)) {
                    return@withContext RemoteSyncResult.IntegrityMismatch
                }

                val existingMasterCount = database.wordDao().countActiveMasterWords()
                val isInitialLoad = currentVersion == 0 || existingMasterCount == 0
                val syncResult = mergeFromSeedFile(tempRemoteFile, remoteMeta.version, isInitialLoad)
                RemoteSyncResult.Updated(syncResult = syncResult, meta = remoteMeta)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RemoteSyncResult.NetworkError(e.message ?: "DB 다운로드 실패")
            } finally {
                if (tempRemoteFile.exists()) tempRemoteFile.delete()
            }
        }
    }

    private suspend fun mergeFromSeedFile(
        seedFile: File,
        targetVersion: Int,
        isInitialLoad: Boolean
    ): MasterSyncResult {
        val seedData = readSeedDatabase(seedFile)
        val now = System.currentTimeMillis()
        var addedWords = 0
        var updatedWords = 0
        var deactivatedWords = 0

        database.withTransaction {
            val wordDao = database.wordDao()
            val hanjaDao = database.hanjaDao()
            val studyStateDao = database.studyStateDao()

            // 1. 상용한자 사전 Upsert
            seedData.hanja.chunked(500).forEach { chunk -> hanjaDao.upsertAll(chunk) }

            // 2. 마스터 단어 Diff 계산 (source='USER' 단어는 전혀 조회/수정하지 않음)
            val existingMasters = wordDao.getAllMasterWords()
            val plan = MasterDbMergePlanner.plan(existingMasters, seedData.words)

            val masterIdToLocalId = HashMap<String, Long>(existingMasters.size + plan.toInsert.size)
            existingMasters.forEach { w -> w.masterId?.let { masterIdToLocalId[it] = w.id } }

            // 2-a. 신규 마스터 단어 삽입 + 기본 학습상태(암기대상=true) 생성
            val newStates = ArrayList<UserStudyStateEntity>(plan.toInsert.size)
            for (seed in plan.toInsert) {
                val insertedId = wordDao.insertWord(
                    WordEntity(
                        masterId = seed.masterId,
                        source = "MASTER",
                        expression = seed.expression,
                        reading = seed.reading,
                        meaning = seed.meaning,
                        jlptLevel = seed.jlptLevel,
                        posCodes = seed.posCodes,
                        pitchHint = seed.pitchHint,
                        isActive = true,
                        createdAt = seed.createdAt,
                        updatedAt = seed.updatedAt
                    )
                )
                masterIdToLocalId[seed.masterId] = insertedId
                newStates += UserStudyStateEntity(wordId = insertedId, isTarget = true)
                addedWords++
            }
            newStates.chunked(500).forEach { chunk -> studyStateDao.insertIgnoreAll(chunk) }

            // 2-b. 변경된 기존 마스터 단어 내용만 갱신 (id와 UserStudyState/Wordbook은 100% 보존)
            for ((existing, seed) in plan.toUpdate) {
                wordDao.updateWord(
                    existing.copy(
                        expression = seed.expression,
                        reading = seed.reading,
                        meaning = seed.meaning,
                        jlptLevel = seed.jlptLevel,
                        posCodes = seed.posCodes,
                        pitchHint = seed.pitchHint,
                        isActive = true,
                        updatedAt = seed.updatedAt
                    )
                )
                updatedWords++
            }

            // 2-c. 마스터에서 제거된 단어는 소프트 비활성화 (사용자 기록 무결성 유지)
            for (deactId in plan.toDeactivateMasterIds) {
                wordDao.deactivateMasterWord(deactId, now)
                deactivatedWords++
            }

            // 3. 마스터 예문 갱신 (source='MASTER'만 일괄 교체하여 삭제된 예문 정리 및 사용자 예문 보존)
            if (!isInitialLoad) {
                wordDao.deleteAllMasterExamples()
            }
            val examplesByMaster = seedData.examples.groupBy { it.masterId }
            val examplesToInsert = ArrayList<WordExampleEntity>(seedData.examples.size)
            for ((masterId, exList) in examplesByMaster) {
                val localWordId = masterIdToLocalId[masterId] ?: continue
                exList.forEach { ex ->
                    examplesToInsert += WordExampleEntity(
                        wordId = localWordId,
                        masterExampleId = ex.exampleId,
                        sentenceRuby = ex.sentenceRuby,
                        translation = ex.translation,
                        source = "MASTER",
                        sortOrder = ex.sortOrder
                    )
                }
            }
            examplesToInsert.chunked(500).forEach { chunk -> wordDao.insertExamples(chunk) }
        }

        prefsRepo.setAppliedMasterVersion(targetVersion)

        return MasterSyncResult(
            synced = true,
            isInitialLoad = isInitialLoad,
            version = targetVersion,
            addedWords = addedWords,
            updatedWords = updatedWords,
            deactivatedWords = deactivatedWords
        )
    }

    private fun openHttpsConnection(
        url: String,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): HttpURLConnection {
        val conn = URI.create(url).toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-cache")
        return conn
    }

    private fun downloadText(
        url: String,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): String {
        val conn = openHttpsConnection(url, connectTimeoutMs, readTimeoutMs)
        return try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP $code")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadToFile(url: String, target: File) {
        val conn = openHttpsConnection(url)
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP $code")
            }
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(8192)
                    var totalBytes = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_DB_DOWNLOAD_BYTES) {
                            throw IOException("허용된 최대 DB 파일 크기를 초과했습니다.")
                        }
                        output.write(buf, 0, read)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private data class SeedBundle(
        val words: List<SeedWordRecord>,
        val examples: List<SeedExampleRecord>,
        val hanja: List<HanjaEntity>
    )

    private fun readSeedDatabase(file: File): SeedBundle {
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return db.use { sqlite ->
            val words = mutableListOf<SeedWordRecord>()
            sqlite.rawQuery(
                "SELECT master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, created_at, updated_at FROM words WHERE is_active = 1",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    words += SeedWordRecord(
                        masterId = c.getString(0),
                        expression = c.getString(1),
                        reading = c.getString(2),
                        meaning = c.getString(3),
                        jlptLevel = c.getString(4),
                        posCodes = c.getString(5),
                        pitchHint = c.getString(6) ?: "",
                        createdAt = c.getLong(7),
                        updatedAt = c.getLong(8)
                    )
                }
            }

            val examples = mutableListOf<SeedExampleRecord>()
            sqlite.rawQuery(
                "SELECT example_id, master_id, sentence_ruby, translation, sort_order FROM word_examples",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    examples += SeedExampleRecord(
                        exampleId = c.getString(0),
                        masterId = c.getString(1),
                        sentenceRuby = c.getString(2),
                        translation = c.getString(3),
                        sortOrder = c.getInt(4)
                    )
                }
            }

            val hanja = mutableListOf<HanjaEntity>()
            sqlite.rawQuery(
                "SELECT character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level FROM hanja",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    hanja += HanjaEntity(
                        character = c.getString(0),
                        onReading = c.getString(1) ?: "",
                        kunReading = c.getString(2) ?: "",
                        koreanMeaning = c.getString(3) ?: "",
                        strokeCount = c.getInt(4),
                        jlptLevel = c.getString(5) ?: "NONE"
                    )
                }
            }

            SeedBundle(words, examples, hanja)
        }
    }

    companion object {
        const val ASSET_DB_NAME = "master_vocab.db"
        const val ASSET_META_NAME = "master_meta.json"
        const val REMOTE_DB_BASE_URL = "https://darkkaiser.github.io/kotoba/db"
        const val STARTUP_META_TIMEOUT_MS = 2_000
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_DB_DOWNLOAD_BYTES = 20L * 1024L * 1024L
    }
}
