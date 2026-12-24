pluginManagement {
    repositories {
        // اختياري: مستودع Maven محلي لو الشبكة مقفولة
        // IQRA_LOCAL_MAVEN_PATH=/path/to/local-maven
        val localMaven = System.getenv("IQRA_LOCAL_MAVEN_PATH")
        if (!localMaven.isNullOrBlank()) {
            maven { url = uri("file://$localMaven") }
        } else {
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val localMaven = System.getenv("IQRA_LOCAL_MAVEN_PATH")
        if (!localMaven.isNullOrBlank()) {
            maven { url = uri("file://$localMaven") }
        } else {
            google()
            mavenCentral()
        }
    }
}
rootProject.name = "Iqra"
include(":app")
