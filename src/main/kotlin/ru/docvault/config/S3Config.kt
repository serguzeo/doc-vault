package ru.docvault.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import java.net.URI

@ConfigurationProperties("docvault.s3")
data class S3Properties(
    val endpoint: URI,
    val downloadEndpoint: URI,
    val region: String,
    val bucket: String,
    val accessKey: String,
    val secretKey: String,
)

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(S3Properties::class)
class S3Config(private val properties: S3Properties) {
    private val credentials = StaticCredentialsProvider.create(
        AwsBasicCredentials.create(properties.accessKey, properties.secretKey)
    )

    private val configuration = S3Configuration.builder()
        .pathStyleAccessEnabled(true)
        .build()

    @Bean
    fun s3Client(): S3Client = S3Client.builder()
        .endpointOverride(properties.endpoint)
        .region(Region.of(properties.region))
        .credentialsProvider(credentials)
        .serviceConfiguration(configuration)
        .build()

    @Bean
    fun s3Presigner(): S3Presigner = S3Presigner.builder()
        .endpointOverride(properties.downloadEndpoint)
        .region(Region.of(properties.region))
        .credentialsProvider(credentials)
        .serviceConfiguration(configuration)
        .build()
}
