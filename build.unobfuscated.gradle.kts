plugins {
	id("net.fabricmc.fabric-loom")
}

version = "${property("mod_version")}+fabric-${sc.current.version}"
group = property("mod_group") as String
base.archivesName = "vein_farming"

repositories {
	maven("https://maven.terraformersmc.com/releases/") { name = "TerraformersMC" }
}

loom {
	mods {
		register("vein_farming") {
			sourceSet(sourceSets.main.get())
		}
	}
	runs {
		named("client") {
			ideConfigGenerated(true)
			runDir("run")
		}
	}
}

dependencies {
	minecraft("com.mojang:minecraft:${property("minecraft_version")}")
	implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
	implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
	compileOnly("com.terraformersmc:modmenu:${property("modmenu_version")}")
}

apply(from = rootProject.file("gradle/common.gradle.kts"))

sourceSets.configureEach {
	java.exclude(
		"com/velorise/veinfarming/client/ClientEventHandler.java",
	)
}

tasks.withType<ProcessResources>().configureEach {
	exclude("META-INF/neoforge.mods.toml", "META-INF/mods.toml")
}
