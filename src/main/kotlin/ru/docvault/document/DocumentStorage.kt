package ru.docvault.document

import org.springframework.stereotype.Component
import ru.docvault.config.S3Properties
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.HeadObjectResponse
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.io.InputStream
import java.time.Duration
import java.time.Instant

data class StoredDocument(val id: String, val filename: String, val size: Long, val uploadedAt: Instant)

@Component
class DocumentStorage(
    private val s3: S3Client,
    private val presigner: S3Presigner,
    private val properties: S3Properties,
) {
    fun save(owner: String, id: String, filename: String, size: Long, stream: InputStream) {
        s3.putObject(
            {
                it.bucket(properties.bucket)
                    .key(key(owner, id))
                    .contentType("application/pdf")
                    .metadata(mapOf("owner" to owner, "filename" to encodeFilename(filename)))
                    .tagging("type=original&visibility=private")
            },
            RequestBody.fromInputStream(stream, size),
        )
    }

    fun list(owner: String): List<StoredDocument> {
        val prefix = prefix(owner)
        return s3.listObjectsV2Paginator { it.bucket(properties.bucket).prefix(prefix) }
            .contents()
            .asSequence()
            .filter { it.key().endsWith(".pdf") }
            .mapNotNull { item ->
                val metadata = head(item.key()) ?: return@mapNotNull null
                StoredDocument(
                    id = item.key().removePrefix(prefix).removeSuffix(".pdf"),
                    filename = metadata.metadata()["filename"]?.let(::decodeFilename)
                        ?: item.key().substringAfterLast('/'),
                    size = item.size(),
                    uploadedAt = item.lastModified(),
                )
            }
            .toList()
    }

    fun metadata(owner: String, id: String): Map<String, String>? = head(key(owner, id))?.metadata()

    fun downloadUrl(owner: String, id: String, ttl: Duration): String =
        presigner.presignGetObject {
            it.signatureDuration(ttl)
                .getObjectRequest { request -> request.bucket(properties.bucket).key(key(owner, id)) }
        }.url().toExternalForm()

    private fun head(key: String): HeadObjectResponse? =
        try {
            s3.headObject { it.bucket(properties.bucket).key(key) }
        } catch (exception: S3Exception) {
            if (exception.statusCode() == 404) null else throw exception
        }

    private fun prefix(owner: String) = "docs/$owner/originals/"

    private fun key(owner: String, id: String) = "${prefix(owner)}$id.pdf"
}
