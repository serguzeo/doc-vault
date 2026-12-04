package ru.docvault.web

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MaxUploadSizeExceededException
import org.springframework.web.multipart.support.MissingServletRequestPartException
import ru.docvault.document.DocumentAccessDenied
import ru.docvault.document.DocumentNotFound
import ru.docvault.document.UnsupportedDocumentFormat

@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(UnsupportedDocumentFormat::class)
    fun unsupportedFormat() = error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FORMAT")

    @ExceptionHandler(DocumentNotFound::class)
    fun notFound() = error(HttpStatus.NOT_FOUND, "NOT_FOUND")

    @ExceptionHandler(DocumentAccessDenied::class)
    fun forbidden() = error(HttpStatus.FORBIDDEN, "FORBIDDEN")

    @ExceptionHandler(MissingServletRequestPartException::class)
    fun missingFile() = error(HttpStatus.BAD_REQUEST, "MISSING_FILE")

    @ExceptionHandler(MaxUploadSizeExceededException::class)
    fun fileTooLarge() = error(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE")

    private fun error(status: HttpStatus, code: String): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(status).body(mapOf("error" to code))
}
