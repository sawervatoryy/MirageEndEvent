plugins {
    java
}

group = "ru.miragestudio"
version = "0.1"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")

    // PlayerPoints, PlaceholderAPI и WorldEdit/FAWE берутся из папки libs/ (скопируйте jar-файлы с вашего сервера).
    // Так сборка не зависит от внешних репозиториев и версий.
    compileOnly(fileTree("libs") { include("*.jar") })

    // SQLite JDBC НЕ нужен при компиляции и НЕ шейдится: Paper скачает его сам через `libraries` в plugin.yml
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.processResources {
    filteringCharset = "UTF-8"
    inputs.property("version", project.version)
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}
