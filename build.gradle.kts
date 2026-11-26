plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

repositories {
    mavenCentral()

    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        val localIdePath = providers.gradleProperty("localIdePath").orNull
        if (localIdePath != null) local(localIdePath)
        else intellijIdea(providers.gradleProperty("ideVersion").get())
    }
}

subprojects {
    apply {
        plugin(JavaPlugin::class.java)
        plugin("org.jetbrains.kotlin.jvm")
    }

    group = "com.intellij.remoterobot"

    kotlin {
        jvmToolchain(25)
    }

    repositories {
        mavenCentral()
    }

    dependencies {
        implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
    }

    if (name in listOf("remote-robot", "remote-fixtures", "robot-server-plugin", "robot-server-core", "ide-launcher", "test-recorder")) {
        apply {
            plugin("maven-publish")
        }

        configure<PublishingExtension> {
            repositories {
                maven {
                    name = "SpaceInternal"
                    url = uri("https://packages.jetbrains.team/maven/p/iuia/qa-automation-maven")
                    credentials {
                        username = System.getenv("SPACE_INTERNAL_ACTOR")
                        password = System.getenv("SPACE_INTERNAL_TOKEN")
                    }
                }
                maven {
                    name = "SpacePublic"
                    url = uri("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies")
                    credentials {
                        username = System.getenv("SPACE_ACTOR")
                        password = System.getenv("SPACE_TOKEN")
                    }
                }
            }
        }
    }
}

ext {
    val publishVersion: String =
        get("rr_main_version") as String + "." + get("rr_build") + if (System.getenv("RUN_NUMBER") != null) {
            "." + System.getenv("RUN_NUMBER")
        } else {
            ""
        }
    set("publish_version", publishVersion)
}

