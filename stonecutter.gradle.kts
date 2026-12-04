plugins {
	id("dev.kikugie.stonecutter")
	id("net.fabricmc.fabric-loom") version "1.19-SNAPSHOT" apply false
	id("net.fabricmc.fabric-loom-remap") version "1.19-SNAPSHOT" apply false
	id("net.neoforged.moddev") version "2.0.148" apply false
	id("net.neoforged.moddev.legacyforge") version "2.0.148" apply false
	id("net.minecraftforge.gradle") version "7.0.40" apply false
}

// Keep active version at 26.3 (one-way renames below translate 26.3 -> older versions).
stonecutter active "26.3"

stonecutter parameters {
	val loader = when {
		current.project.endsWith("-neoforge") -> "neoforge"
		current.project.endsWith("-forge") -> "forge"
		else -> "fabric"
	}
	constants.match(loader, "fabric", "neoforge", "forge")

	// One-way API renames from 26.3 -> older versions
	val before263 = listOf(
		"SoundEvents\\.HOE_TILL\\.value\\(\\)" to "SoundEvents.HOE_TILL",
		"player\\.swing\\(hand,\\s*player\\.getItemInHand\\(hand\\)\\.getInteractAnimation\\(\\),\\s*true\\)" to "player.swing(hand, true)",
		"serverPlayer\\.swing\\(hand,\\s*serverPlayer\\.getItemInHand\\(hand\\)\\.getInteractAnimation\\(\\),\\s*true\\)" to "serverPlayer.swing(hand, true)",
		"player\\.swing\\(hand,\\s*player\\.getItemInHand\\(hand\\)\\.getInteractAnimation\\(\\),\\s*false\\)" to "player.swing(hand)",
		"InputConstants\\.Type\\.KEYBOARD" to "InputConstants.Type.KEYSYM",
		"InputConstants\\.KEY_LSHIFT" to "org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT",
		"ModConfig\\.Type\\.LOCAL" to "ModConfig.Type.COMMON",
	)

	val before262 = listOf(
		"\\.gui\\.setScreen\\(" to ".setScreen(",
		"\\.gui\\.screen\\(\\)" to ".screen",
		"\\.mainCamera\\(\\)" to ".getMainCamera()",
	)

	val before26 = listOf(
		"\\bGuiGraphicsExtractor\\b" to "GuiGraphics",
		"\\b(guiGraphics|graphics)\\.text\\(" to "$1.drawString(",
		"\\b(guiGraphics|graphics)\\.centeredText\\(" to "$1.drawCenteredString(",
		"\\bextractRenderState\\(" to "render(",
		"\\bextractContent\\(" to "renderContent(",
		"\\bFarmlandBlock\\b" to "FarmBlock",
		"\\bNetherFungusBlock\\b" to "FungusBlock",
		"\\bBlockTags\\.SUPPORTS_BAMBOO\\b" to "BlockTags.BAMBOO_PLANTABLE_ON",
		"serverLevel\\.getRandom\\(\\)" to "serverLevel.random",
		"\\.sendOverlayMessage\\(([^)]+)\\)" to ".displayClientMessage($1, true)",
		"import net\\.fabricmc\\.fabric\\.api\\.client\\.keymapping\\.v1\\.KeyMappingHelper;" to "import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;",
		"\\bKeyMappingHelper\\.registerKeyMapping\\(" to "KeyBindingHelper.registerKeyBinding(",
		"\\bPayloadTypeRegistry\\.serverboundPlay\\(" to "PayloadTypeRegistry.playC2S(",
		"\\bModList\\.isLoaded\\(" to "ModList.get().isLoaded(",
	)

	val before1_21_11 = listOf(
		"\\bIdentifier\\b" to "ResourceLocation",
		"\\.identifier\\(\\)" to ".location()",
		"\\.getNonEquipmentItems\\(\\)" to ".items",
		"(BuiltInRegistries\\.[A-Z_]+)\\.getValue\\(" to "$1.get(",
		"\\.level\\(\\)\\.getServer\\(\\)" to ".server",
		"\\.getWindow\\(\\)\\.handle\\(\\)" to ".getWindow().getWindow()",
		"FMLEnvironment\\.getDist\\(\\)" to "FMLEnvironment.dist",
		"import net\\.neoforged\\.neoforge\\.client\\.network\\.ClientPacketDistributor;" to "import net.neoforged.neoforge.network.PacketDistributor;",
		"\\bClientPacketDistributor\\.sendToServer\\(" to "PacketDistributor.sendToServer(",
		"\\.isClientSide\\(\\)" to ".isClientSide",
	)

	val before1_21_1 = listOf(
		"(?:net\\.minecraft\\.resources\\.)?\\b(?:Identifier|ResourceLocation)\\.fromNamespaceAndPath\\(" to "new net.minecraft.resources.ResourceLocation(",
		"(?:net\\.minecraft\\.resources\\.)?\\b(?:Identifier|ResourceLocation)\\.withDefaultNamespace\\(" to "new net.minecraft.resources.ResourceLocation(\"minecraft\", ",
		"ItemStack\\.isSameItemSameComponents\\(" to "ItemStack.isSameItemSameTags(",
		"Blocks\\.SHORT_GRASS\\b" to "Blocks.GRASS",
		"Items\\.SHORT_GRASS\\b" to "Items.GRASS",
	)

	for ((renamedIn, renames) in listOf(
		"26.3" to before263,
		"26.2" to before262,
		"26.1" to before26,
		"1.21.11" to before1_21_11,
		"1.21.1" to before1_21_1,
	)) {
		for ((pattern, older) in renames) {
			replacements.regex(current.parsed < renamedIn) {
				replace(pattern, older, "(?!)", "never")
			}
		}
	}

	// One-way API renames from 26.3 -> 26.4+
	val since264 = listOf(
		"\\bLevelRenderContext\\b" to "LevelSubmitContext",
	)
	for ((pattern, newer) in since264) {
		replacements.regex(current.parsed >= "26.4") {
			replace(pattern, newer, "(?!)", "never")
		}
	}

	val forgePackages = listOf(
		"import net\\.neoforged\\.neoforge\\.common\\.ModConfigSpec;" to "import net.minecraftforge.common.ForgeConfigSpec;",
		"\\bModConfigSpec\\b" to "ForgeConfigSpec",
	)
	for ((pattern, forge) in forgePackages) {
		replacements.regex(loader == "forge") {
			replace(pattern, forge, "(?!)", "never")
		}
	}
}

if (gradle.startParameter.taskNames.any { "active project" in it }) evaluationDependsOnChildren()
