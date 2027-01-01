plugins {
    id("java-library")
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
    maven("https://repo.phoenixplugins.com/repository/maven-public/")
    maven("https://maven.playpro.com")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.+")
    compileOnly("com.github.OpenVdra:SmartSpawner:1.9.0")
    compileOnly("net.dmulloy2:ProtocolLib:5.4.0")
    compileOnly("com.phoenixplugins.phoenixshop:api:1.7.1")
    compileOnly("net.coreprotect:coreprotect:25.0")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("io.papermc.paper:paper-api:26.2.build.+")
    testImplementation("com.github.OpenVdra:SmartSpawner:1.9.0")
    testImplementation("net.coreprotect:coreprotect:25.0")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    test {
        useJUnitPlatform()
    }
    runServer {
        // Configure the Minecraft version for our task.
        // This is the only required configuration besides applying the plugin.
        // Your plugin's jar (or shadowJar if present) will be used automatically.
        minecraftVersion("26.2")
        jvmArgs("-Xms2G", "-Xmx2G")
    }

    processResources {
        val props = mapOf("version" to version, "description" to project.description)
        inputs.property("pluginVersion", version.toString())
        inputs.property("pluginDescription", project.description ?: "")
        filesMatching("plugin.yml") {
            expand(props)
        }
    }
}
