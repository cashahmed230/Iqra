pluginManagement {
    repositories {
        // في بيئة البناء هنا Java لا يتوافق مع بروكسي الخروج،
        // فبنستخدم مستودع Maven محلي (ملفات) عند ضبط IQRA_LOCAL_MAVEN=1
        if (System.getenv("IQRA_LOCAL_MAVEN") == "1") {
            maven { url = uri("file:///home/hatch/workspace/tools/local-maven") }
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
        if (System.getenv("IQRA_LOCAL_MAVEN") == "1") {
            maven { url = uri("file:///home/hatch/workspace/tools/local-maven") }
        } else {
            google()
            mavenCentral()
        }
    }
}
rootProject.name = "Iqra"
include(":app")
