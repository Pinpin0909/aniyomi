@file:OptIn(ExperimentalSerializationApi::class)

package mihon.domain.extensionrepo.service

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import mihon.domain.extensionrepo.model.ExtensionRepo
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

class ExtensionRepoService(
    networkHelper: NetworkHelper,
    private val json: Json,
    private val protoBuf: ProtoBuf,
) {
    val client = networkHelper.client

    suspend fun fetchRepoDetails(
        repo: String,
    ): ExtensionRepo? {
        return withIOContext {
            val baseUrl = repo.trimEnd('/')
            var lastError: Throwable? = null

            try {
                with(json) {
                    client.newCall(GET("$baseUrl/repo.json"))
                        .awaitSuccess()
                        .parseAs<ExtensionRepoMetaDto>()
                        .toExtensionRepo(baseUrl = baseUrl)
                }.let { return@withIOContext it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }

            for (indexFile in listOf("index.pb", "index.json")) {
                try {
                    val response = client.newCall(GET("$baseUrl/$indexFile")).awaitSuccess()
                    val store = if (indexFile.endsWith(".pb")) {
                        val rawBytes = response.body.bytes()
                        val bytes = if (rawBytes.size >= 2 &&
                            rawBytes[0] == 0x1f.toByte() &&
                            rawBytes[1] == 0x8b.toByte()
                        ) {
                            GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() }
                        } else {
                            rawBytes
                        }
                        protoBuf.decodeFromByteArray<ExtensionRepoStoreMetaDto>(bytes)
                    } else {
                        with(json) {
                            response.parseAs<ExtensionRepoStoreMetaDto>()
                        }
                    }
                    return@withIOContext store.toExtensionRepo(baseUrl = baseUrl)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }

            logcat(LogPriority.ERROR, lastError) { "Failed to fetch repo details" }
            null
        }
    }
}
