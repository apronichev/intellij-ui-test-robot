version = rootProject.ext["publish_version"] as String

plugins {
    id("org.jetbrains.intellij.platform")
}

repositories {
    intellijPlatform {
        defaultRepositories()
    }
}


dependencies {
    api(project(":robot-server-core"))
    api(project(":remote-fixtures"))

    intellijPlatform {
        val localIdePath = providers.gradleProperty("localIdePath").orNull
        if (localIdePath != null) local(localIdePath)
        else intellijIdea(providers.gradleProperty("ideVersion").get())
    }
}

tasks.named<Jar>("jar") {
    exclude("META-INF/plugin.xml")
}

// Create sources Jar from main kotlin sources
val sourcesJar by tasks.creating(Jar::class) {
    group = JavaBasePlugin.DOCUMENTATION_GROUP
    description = "Assembles sources JAR"
    archiveClassifier.set("sources")
    from(sourceSets.main.get().allSource)
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            untilBuild = provider { null }
        }
    }
}

publishing {
    publications {
        register("testRecorderJar", MavenPublication::class) {
            from(components["java"])
            groupId = project.group as String
            artifactId = "test-recorder"
            version = rootProject.ext["publish_version"] as String
            val sourcesJar by tasks.getting(Jar::class)
            artifact(sourcesJar)
        }
    }
}
