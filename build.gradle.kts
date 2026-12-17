plugins {
    java
    id("net.neoforged.moddev") version "2.0.147"
}

group = "io.github.antonovichkorp1985maker.packcompatfixes"
version = "1.0.5"

base {
    archivesName.set("packcompatfixes")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

neoForge {
    version = "21.1.251"
    mods {
        create("packcompatfixes") {
            sourceSet(sourceSets.main.get())
        }
    }
}
