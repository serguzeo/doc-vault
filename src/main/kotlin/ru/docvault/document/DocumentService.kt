package ru.docvault.document

import org.springframework.stereotype.Service
import java.io.InputStream
import java.time.Duration
import java.util.UUID

data class UploadedDocument(val id: String, val filename: String)
data class DocumentDownload(val url: String, val expiresIn: Long)

class UnsupportedDocumentFormat : RuntimeException()
class DocumentNotFound : RuntimeException()
class DocumentAccessDenied : RuntimeException()

@Service
class DocumentService(private val storage: DocumentStorage) {
    private val downloadTtl = Duration.ofHours(1)

    fun upload(
        owner: String,
        filename: String?,
        contentType: String?,
        size: Long,
        openStream: () -> InputStream,
    ): UploadedDocument {
        if (filename == null || !filename.endsWith(".pdf", ignoreCase = true) ||
            !contentType.equals("application/pdf", ignoreCase = true)
        ) {
            throw UnsupportedDocumentFormat()
        }

        val id = UUID.randomUUID().toString()
        openStream().use { storage.save(owner, id, filename, size, it) }
        return UploadedDocument(id, filename)
    }

    fun list(owner: String): List<StoredDocument> = storage.list(owner)

    fun download(owner: String, id: String): DocumentDownload {
        if (id.contains('/')) throw DocumentNotFound()
        val metadata = storage.metadata(owner, id) ?: throw DocumentNotFound()
        if (metadata["owner"] != owner) throw DocumentAccessDenied()
        return DocumentDownload(storage.downloadUrl(owner, id, downloadTtl), downloadTtl.seconds)
    }
}
