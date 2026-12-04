plugins {
	id("net.neoforged.moddev")
}

version = "${property("mod_version")}+neoforge-${findProperty("minecraft_label") ?: sc.current.version}"
group = property("mod_group") as String
base.archivesName = "vein_farming"

neoForge {
	version = property("neoforge_version") as String
	addModdingDependenciesTo(sourceSets.test.get())

	mods {
		register("vein_farming") {
			sourceSet(sourceSets.main.get())
		}
	}

	runs {
		register("client") {
			client()
			gameDirectory = project.file("run")
			loadedMods = listOf(mods["vein_farming"])
		}
	}
}

apply(from = rootProject.file("gradle/common.gradle.kts"))

sourceSets.configureEach {
	java.exclude(
		"com/velorise/veinfarming/client/VeinFarmingClientMod.java",
		"com/velorise/veinfarming/client/ModMenuIntegration.java",
		"com/velorise/veinfarming/mixin/**",
	)
}

tasks.withType<ProcessResources>().configureEach {
	exclude("fabric.mod.json", "vein_farming.mixins.json", "META-INF/mods.toml")
}
