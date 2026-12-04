package ru.docvault.document

import java.util.Base64

private const val ENCODED_PREFIX = "=?UTF-8?B?"
private const val ENCODED_SUFFIX = "?="

internal fun encodeFilename(filename: String): String {
    if (filename.all { it in ' '..'~' } && !filename.startsWith(ENCODED_PREFIX)) return filename
    val encoded = Base64.getEncoder().encodeToString(filename.encodeToByteArray())
    return ENCODED_PREFIX + encoded + ENCODED_SUFFIX
}

internal fun decodeFilename(value: String): String {
    if (!value.startsWith(ENCODED_PREFIX) || !value.endsWith(ENCODED_SUFFIX)) return value
    val encoded = value.removePrefix(ENCODED_PREFIX).removeSuffix(ENCODED_SUFFIX)
    return try {
        Base64.getDecoder().decode(encoded).decodeToString(throwOnInvalidSequence = true)
    } catch (_: IllegalArgumentException) {
        value
    } catch (_: java.nio.charset.CharacterCodingException) {
        value
    }
}
