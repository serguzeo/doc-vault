package ru.docvault.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

const val API_KEY_HEADER = "X-API-Key"

@Component
class ApiKeyFilter : OncePerRequestFilter() {
    private val keyPattern = Regex("[A-Za-z0-9_-]+")

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val key = request.getHeader(API_KEY_HEADER)
        if (key == null || !keyPattern.matches(key)) {
            response.status = HttpServletResponse.SC_UNAUTHORIZED
            response.contentType = MediaType.APPLICATION_JSON_VALUE
            response.characterEncoding = Charsets.UTF_8.name()
            response.writer.write("""{"error":"UNAUTHORIZED"}""")
            return
        }
        chain.doFilter(request, response)
    }
}
