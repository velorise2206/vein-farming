plugins {
	`java-library`
	id("net.minecraftforge.gradle")
}

version = "${property("mod_version")}+forge-${findProperty("minecraft_label") ?: sc.current.version}"
group = property("mod_group") as String
base.archivesName = "vein_farming"

val mcVer = property("minecraft_version").toString()
val forgeVer = property("forge_version").toString()

repositories {
	minecraft.mavenizer(repositories)
	maven(fg.forgeMaven)
	maven(fg.minecraftLibsMaven)
	mavenCentral()
}

minecraft {
	mappings("official", mcVer)
	runs {
		register("client") {
			workingDir.set(project.file("run"))
		}
		register("server") {
			workingDir.set(project.file("run"))
		}
	}
}

dependencies {
	implementation(minecraft.dependency("net.minecraftforge:forge:$mcVer-$forgeVer"))
}

apply(from = rootProject.file("gradle/common.gradle.kts"))

sourceSets.configureEach {
	java.exclude(
		"com/velorise/veinfarming/client/VeinFarmingClientMod.java",
		"com/velorise/veinfarming/client/ModMenuIntegration.java",
		"com/velorise/veinfarming/mixin/**",
	)
	val dir = layout.buildDirectory.dir("sourcesSets/$name")
	output.setResourcesDir(dir.get().asFile)
	java.destinationDirectory.set(dir)
}

tasks.named<ProcessResources>("processResources") {
	exclude("fabric.mod.json", "vein_farming.mixins.json", "META-INF/neoforge.mods.toml")
	mustRunAfter(tasks.named("compileJava"))
	doNotTrackState("Shares output directory with compileJava for ForgeGradle 7")
}

tasks.named<Jar>("jar") {
	val modId = project.property("mod_id").toString()
	val modAuthors = project.property("mod_authors").toString()
	manifest {
		attributes(
			"Specification-Title" to modId,
			"Specification-Vendor" to modAuthors,
			"Specification-Version" to "1",
			"Implementation-Title" to project.name,
			"Implementation-Version" to archiveVersion.get(),
			"Implementation-Vendor" to modAuthors,
		)
	}
}
