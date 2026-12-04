package ru.docvault.document

import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.docvault.web.API_KEY_HEADER
import java.time.Instant

data class UploadResponse(val docId: String, val filename: String)
data class DocumentResponse(val docId: String, val filename: String, val size: Long, val uploadedAt: Instant)
data class DocumentsResponse(val documents: List<DocumentResponse>)

@RestController
@RequestMapping("/api/v1/documents")
class DocumentController(private val documents: DocumentService) {
    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    @ResponseStatus(HttpStatus.CREATED)
    fun upload(
        @RequestHeader(API_KEY_HEADER) owner: String,
        @RequestPart("file") file: MultipartFile,
    ): UploadResponse {
        val document = documents.upload(owner, file.originalFilename, file.contentType, file.size, file::getInputStream)
        return UploadResponse(document.id, document.filename)
    }

    @GetMapping
    fun list(@RequestHeader(API_KEY_HEADER) owner: String): DocumentsResponse =
        DocumentsResponse(documents.list(owner).map { DocumentResponse(it.id, it.filename, it.size, it.uploadedAt) })

    @GetMapping("/{docId}/url")
    fun download(
        @RequestHeader(API_KEY_HEADER) owner: String,
        @PathVariable docId: String,
    ): DocumentDownload = documents.download(owner, docId)
}
