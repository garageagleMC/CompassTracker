package net.garageagle.compasstracker.mixin;

import net.garageagle.compasstracker.CompassTracker;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.TeleportTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerEntity.class)
public class ServerPlayerEntityMixin {
    @Inject(method = "teleportTo(Lnet/minecraft/world/TeleportTarget;)Lnet/minecraft/server/network/ServerPlayerEntity;", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/PlayerManager;sendCommandTree(Lnet/minecraft/server/network/ServerPlayerEntity;)V"))
    private void onMoveToWorld(TeleportTarget teleportTarget, CallbackInfoReturnable<ServerPlayerEntity> cir) {
        var player = (ServerPlayerEntity) (Object) this;
        var originWorld = player.getServerWorld();
        var destinationWorld = teleportTarget.world();
        BlockPos originPos = player.getBlockPos();
        BlockPos destinationPos = BlockPos.ofFloored(teleportTarget.position());

        /*
        player.sendMessage(Text.literal("%s went from %s in %s to %s in %s"
                .formatted(player.getName().getString(),
                        originPos.toShortString(),
                        originWorld.getDimensionEntry().getIdAsString(),
                        destinationPos.toShortString(),
                        destinationWorld.getDimensionEntry().getIdAsString()))
        );
         */

        CompassTracker.playerTrackInfo.compute(player.getUuid(), (uuid, currentTrackInfo) -> {
            var trackInfo = currentTrackInfo != null ? currentTrackInfo : new CompassTracker.TrackInfo();
            
            if (originWorld.getDimensionEntry().matchesId(Identifier.of("minecraft:overworld"))) {
                trackInfo.lastOverworldPos = originPos;
            } else if (originWorld.getDimensionEntry().matchesId(Identifier.of("minecraft:the_nether"))) {
                trackInfo.lastNetherPos = originPos;
            }

            return trackInfo;
        });
    }
}
