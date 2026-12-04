plugins {
	id("net.neoforged.moddev.legacyforge")
}

version = "${property("mod_version")}+forge-${findProperty("minecraft_label") ?: sc.current.version}"
group = property("mod_group") as String
base.archivesName = "vein_farming"

legacyForge {
	version = "${property("minecraft_version")}-${property("forge_version")}"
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
	exclude("fabric.mod.json", "vein_farming.mixins.json", "META-INF/neoforge.mods.toml")
}
