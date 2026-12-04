val targetJavaVer = (project.property("java_version") as String).toInt()
val mcVer = project.property("minecraft_version").toString()
val minLoaderVersion = project.findProperty("min_loader_version")?.toString()
	?: project.findProperty("loader_version")?.toString() ?: "0.16.0"
val packFormat = when (mcVer) {
	"1.20.1" -> "15"
	"1.21.1" -> "34"
	"1.21.11" -> "61"
	else -> "84"
}
val neoforgeIconKey = if (mcVer in setOf("26.2", "26.3", "26.4") || mcVer.startsWith("26.4-")) "iconFile" else "logoFile"

val resourceProps = mapOf(
	"mod_id" to project.property("mod_id").toString(),
	"mod_name" to project.property("mod_name").toString(),
	"mod_version" to project.property("mod_version").toString(),
	"version" to project.property("mod_version").toString(),
	"mod_license" to project.property("mod_license").toString(),
	"mod_authors" to project.property("mod_authors").toString(),
	"mod_description" to project.property("mod_description").toString(),
	"minecraft_version" to mcVer,
	"minecraft_version_range" to (project.findProperty("minecraft_version_range")?.toString()
		?: project.findProperty("minecraft_dep")?.toString() ?: mcVer),
	"minecraft_dep" to (project.findProperty("minecraft_dep")?.toString() ?: "~$mcVer"),
	"min_loader_version" to minLoaderVersion,
	"loader_version_range" to (project.findProperty("loader_version_range")?.toString() ?: "[4,)"),
	"java_version" to targetJavaVer.toString(),
	"java_compatibility_level" to "JAVA_$targetJavaVer",
	"pack_format" to packFormat,
	"neoforge_icon_key" to neoforgeIconKey,
) + listOfNotNull(
	project.findProperty("neo_version_range")?.let { "neo_version_range" to it.toString() },
	project.findProperty("forge_version_range")?.let { "forge_version_range" to it.toString() },
)

tasks.named<ProcessResources>("processResources") {
	val props = resourceProps
	inputs.properties(props)
	inputs.property("mcVer", mcVer)
	if (mcVer == "1.20.1") {
		exclude("data/vein_farming/advancement/**")
	} else {
		exclude("data/vein_farming/advancements/**")
	}
	filesMatching(listOf(
		"fabric.mod.json",
		"pack.mcmeta",
		"META-INF/neoforge.mods.toml",
		"META-INF/mods.toml",
		"vein_farming.mixins.json",
	)) {
		expand(props)
	}
}

tasks.withType<JavaCompile>().configureEach {
	options.release.set(targetJavaVer)
	options.encoding = "UTF-8"
}

val javaToolchains = project.extensions.getByType(JavaToolchainService::class.java)
tasks.withType<JavaExec>().configureEach {
	javaLauncher.set(javaToolchains.launcherFor {
		languageVersion.set(JavaLanguageVersion.of(targetJavaVer))
	})
}

configure<JavaPluginExtension> {
	withSourcesJar()
	sourceCompatibility = JavaVersion.toVersion(targetJavaVer)
	targetCompatibility = JavaVersion.toVersion(targetJavaVer)
}

dependencies {
	"testImplementation"("org.junit.jupiter:junit-jupiter:5.11.4")
	"testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
	useJUnitPlatform()
	javaLauncher.set(javaToolchains.launcherFor {
		languageVersion.set(JavaLanguageVersion.of(targetJavaVer))
	})
}
