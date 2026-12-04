package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
//? if >=26.4 {
//import net.minecraft.core.Holder;
//import net.minecraft.world.level.block.sounds.BlockSoundSet;
//?}

public final class BlockSoundCompat {
    public record SoundInfo(SoundEvent breakSound, SoundEvent placeSound, float volume, float pitch) {}

    private BlockSoundCompat() {}

    public static SoundInfo get(BlockState state, Level level, BlockPos pos, Entity entity) {
        //? if >=26.4 {
        //BlockSoundSet set = (level != null) ? state.getSounds(level) : BlockSoundSet.EMPTY;
        //return new SoundInfo(
        //        set.breakSound().map(Holder::value).orElse(null),
        //        set.placeSound().map(Holder::value).orElse(null),
        //        set.volume(),
        //        set.pitch()
        //);
        //?} else {
        var st = PlatformBridge.getSoundType(state, level, pos, entity);
        return new SoundInfo(st.getBreakSound(), st.getPlaceSound(), st.getVolume(), st.getPitch());
        //?}
    }
}
