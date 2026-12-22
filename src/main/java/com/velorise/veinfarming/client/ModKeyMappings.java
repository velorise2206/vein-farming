package com.velorise.veinfarming.client;

import com.mojang.blaze3d.platform.InputConstants;
//? if fabric && <26.1 {
//import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
//?}
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?}
//? if <26.3 {
//import org.lwjgl.glfw.GLFW;
//?}

public final class ModKeyMappings {

    //? if >=1.21.11 {
    //? if neoforge {
    //public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(
    //        Identifier.fromNamespaceAndPath("vein_farming", "general")
    //);
    //?} else {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("vein_farming", "general")
    );
    //?}
    //?}

    public static final KeyMapping KEY_ACTIVATE = new KeyMapping(
            "key.vein_farming.activate",
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_LSHIFT,
            //? if >=1.21.11 {
            CATEGORY
            //?} else {
            //"key.categories.vein_farming"
            //?}
    );

    public static final KeyMapping KEY_TOGGLE_SMART_PLANT = new KeyMapping(
            "key.vein_farming.toggle_smart_plant",
            InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.getValue(),
            //? if >=1.21.11 {
            CATEGORY
            //?} else {
            //"key.categories.vein_farming"
            //?}
    );

    private static boolean smartPlantEnabled = true;

    public static boolean isSmartPlantEnabled() {
        return smartPlantEnabled;
    }

    public static void setSmartPlantEnabled(boolean enabled) {
        smartPlantEnabled = enabled;
    }

    public static boolean isKeyPhysicallyDown(Minecraft mc, KeyMapping mapping) {
        if (mapping == null || mapping.isUnbound()) {
            return false;
        }
        //? if fabric && >=26.1 {
        InputConstants.Key key = InputConstants.getKey(mapping.saveString());
        //?} elif fabric {
        //InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
        //?} else {
        //InputConstants.Key key = mapping.getKey();
        //?}
        //? if >=26.3 {
        if (key.getValue() < 0) {
            return false;
        }
        if (key.getType() == InputConstants.Type.KEYBOARD) {
            return InputConstants.isKeyDown(key.getValue());
        }
        //?} else {
        //long window = mc.getWindow().handle();
        //if (key.getType() == InputConstants.Type.KEYSYM) {
        //    return GLFW.glfwGetKey(window, key.getValue()) == GLFW.GLFW_PRESS;
        //}
        //if (key.getType() == InputConstants.Type.MOUSE) {
        //    return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        //}
        //?}
        return mapping.isDown();
    }

    public static boolean isKeyActive() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() != null) {
            return false;
        }
        ExternalVeinKeyClient.logCompatStatusOnce(mc);
        if (ExternalVeinKeyClient.hasBoundExternalKeybind(mc)) {
            return ExternalVeinKeyClient.isExternalKeyActive(mc);
        }
        if (!KEY_ACTIVATE.isUnbound()) {
            return isKeyPhysicallyDown(mc, KEY_ACTIVATE);
        }
        return isKeyPhysicallyDown(mc, mc.options.keyShift);
    }

    private ModKeyMappings() {
    }
}
