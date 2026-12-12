package ru.micrup

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication(proxyBeanMethods = false)
class App

fun main(args: Array<String>) {
    runApplication<App>(*args)
}
