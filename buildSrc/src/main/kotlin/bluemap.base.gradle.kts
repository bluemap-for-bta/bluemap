plugins {
    `maven-publish`
}

group = "de.bluecolored"
version = gitVersion()

repositories {
    maven ("https://repo.bluecolored.de/releases") {
        content { includeGroupByRegex ("de\\.bluecolored.*") }
    }
    maven ("https://repo.bluecolored.de/snapshots") {
        content { includeGroupByRegex ("de\\.bluecolored.*") }
    }
    maven ("https://libraries.minecraft.net") {
        content { includeGroup ("com.mojang") }
    }
    mavenCentral()
}
