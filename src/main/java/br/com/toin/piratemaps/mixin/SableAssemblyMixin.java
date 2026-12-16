package br.com.toin.piratemaps.mixin;

import br.com.toin.piratemaps.SableCharts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.SubLevelAssemblyHelper", remap = false)
abstract class SableAssemblyMixin {
    @Inject(method = "moveBlocks", at = @At("HEAD"))
    private static void pirate_maps$carryCharts(ServerLevel level, @Coerce Object transform,
                                                Iterable<BlockPos> blocks, CallbackInfo callback) {
        SableCharts.moveMountedCharts(level, transform, blocks);
    }
}
