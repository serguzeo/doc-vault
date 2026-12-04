package ru.docvault.analytics

import org.springframework.stereotype.Service
import ru.docvault.config.S3Properties
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.S3Exception
import java.time.LocalDate
import java.time.ZoneOffset

@Service
class AnalyticsService(private val s3: S3Client, private val properties: S3Properties) {
    fun rebuild(): String {
        val key = "analytics/${LocalDate.now(ZoneOffset.UTC)}/audit_report.csv"
        val rows = s3.listObjectsV2Paginator { it.bucket(properties.bucket) }
            .contents()
            .asSequence()
            .mapNotNull { auditRow(it.key()) }
        s3.putObject(
            { it.bucket(properties.bucket).key(key).contentType("text/csv; charset=utf-8") },
            RequestBody.fromBytes(AuditCsv.encode(rows)),
        )
        return key
    }

    private fun auditRow(key: String): AuditRow? {
        try {
            val objectMetadata = s3.headObject { it.bucket(properties.bucket).key(key) }
            val tags = s3.getObjectTagging { it.bucket(properties.bucket).key(key) }
            val owner = objectMetadata.metadata()["owner"] ?: ownerFromKey(key)
            val type = tags.tagSet().firstOrNull { it.key() == "type" }?.value().orEmpty()
            return AuditRow(owner, type, objectMetadata.contentLength())
        } catch (exception: S3Exception) {
            if (exception.statusCode() == 404) return null
            throw exception
        }
    }

    private fun ownerFromKey(key: String): String =
        key.split('/', limit = 3).takeIf { it.size == 3 && it[0] == "docs" }?.get(1).orEmpty()
}
