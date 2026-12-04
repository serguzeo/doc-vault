package ru.docvault.analytics

import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class RebuildResponse(val status: String, val key: String)

@RestController
@RequestMapping("/api/v1/analytics")
class AnalyticsController(private val analytics: AnalyticsService) {
    @PostMapping("/rebuild")
    fun rebuild() = RebuildResponse("ok", analytics.rebuild())
}
