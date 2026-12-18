package com.example.filexplorer.data.remote

import com.example.filexplorer.data.db.AppDatabase
import com.example.filexplorer.data.db.RemoteAccountEntity
import com.example.filexplorer.domain.model.*
import com.example.filexplorer.domain.repository.RemoteSource
import com.example.filexplorer.domain.repository.RemoteAccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteAccountRepositoryImpl @Inject constructor(
    private val db: AppDatabase,
    private val cipher: CredentialCipher,
    private val http: OkHttpClient,
) : RemoteAccountRepository {
    private val sources = ConcurrentHashMap<String, RemoteSource>()

    override fun observe() = db.remote().all().map { l -> l.map { it.toDomain() } }

    private fun create(acc: RemoteAccount, password: String): RemoteSource = when (acc.protocol) {
        RemoteProtocol.WEBDAV -> WebDavStorageSource(acc, password, http)
        RemoteProtocol.SMB -> SmbStorageSource(acc, password)
    }

    override suspend fun add(server: NewRemoteServer) = withContext(Dispatchers.IO) {
        runCatching {
            val address = server.address.trim()
            val host = when (server.protocol) {
                RemoteProtocol.WEBDAV -> address.toHttpUrlOrNull()?.host ?: throw IllegalArgumentException("Invalid server address")
                RemoteProtocol.SMB -> {
                    require(address.isNotBlank() && '/' !in address && '\\' !in address) { "Enter the host name or IP only (e.g. 192.168.1.10)" }
                    require(server.share.isNotBlank() && '/' !in server.share) { "Enter the share name (e.g. Public)" }
                    address.substringBefore(':')
                }
            }
            val acc = RemoteAccount(UUID.randomUUID().toString(), server.name.trim().ifEmpty { host }, address, server.username.trim(),
                server.allowInsecure, server.protocol, server.share.trim(), server.domain.trim())
            val src = create(acc, server.password)
            src.connect().getOrThrow()                       // prove the credentials work before saving anything
            db.remote().upsert(RemoteAccountEntity(acc.id, acc.name, acc.url, acc.username, cipher.encrypt(server.password), acc.allowInsecure,
                acc.protocol.name, acc.share, acc.domain))
            sources[acc.id] = src
            acc
        }
    }

    override suspend fun remove(id: String) {
        sources.remove(id); db.remote().delete(id)
    }

    override suspend fun source(id: String): RemoteSource? = withContext(Dispatchers.IO) {
        sources[id] ?: db.remote().get(id)?.let { e ->
            runCatching { create(e.toDomain(), cipher.decrypt(e.passwordCipher)) }.getOrNull()?.also { sources[id] = it }
        }
    }

    private fun RemoteAccountEntity.toDomain() = RemoteAccount(id, name, url, username, allowInsecure,
        runCatching { RemoteProtocol.valueOf(protocol) }.getOrDefault(RemoteProtocol.WEBDAV), share, domain)
}
