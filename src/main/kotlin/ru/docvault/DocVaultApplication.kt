package ru.docvault

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class DocVaultApplication

fun main(args: Array<String>) {
    runApplication<DocVaultApplication>(*args)
}
