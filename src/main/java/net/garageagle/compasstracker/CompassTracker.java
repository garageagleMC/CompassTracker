package net.garageagle.compasstracker;

import com.mojang.authlib.GameProfile;
import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LodestoneTrackerComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Colors;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.GlobalPos;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class CompassTracker implements ModInitializer {
    public static final String MOD_ID = "compasstracker";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final Text TRACKER_NAME = Text.literal("Player Tracker");

    public static final HashMap<UUID, TrackInfo> playerTrackInfo = new HashMap<>();

    public static class TrackInfo {
        public BlockPos lastOverworldPos = null;
        public BlockPos lastNetherPos = null;
    }

    @Override
    public void onInitialize() {
        LOGGER.info("CompassTracker initialized");

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(CommandManager.literal("compass").executes(context -> {
                if (!context.getSource().isExecutedByPlayer() || context.getSource().getPlayer() == null) return 0;
                var player = context.getSource().getPlayer();

                var stack = new ItemStack(Items.COMPASS);
                stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Player Tracker"));
                stack.set(DataComponentTypes.RARITY, Rarity.EPIC);

                player.giveItemStack(stack);
                return 1;
            }));
        });

        UseItemCallback.EVENT.register((playerEntity, world, hand) -> {
            var stack = playerEntity.getStackInHand(hand);
            if (!isPlayerTracker(stack)) return ActionResult.PASS;

            var data = stack.get(DataComponentTypes.CUSTOM_DATA);
            if (data == null) {
                playerEntity.sendMessage(Text.literal("No player selected! Sneak left-click to choose a player to track.").withColor(Colors.LIGHT_RED), false);
                return ActionResult.FAIL;
            }

            var uuid = UUID.fromString(data.copyNbt().getString("uuid").orElseThrow());
            var trackedPlayer = world.getServer().getPlayerManager().getPlayer(uuid);

            return trackPlayer(trackedPlayer, playerEntity, stack);
        });

        AttackBlockCallback.EVENT.register((playerEntity, world, hand, blockPos, direction) -> {
            var player = world.getServer().getPlayerManager().getPlayer(playerEntity.getUuid());
            var stack = player.getStackInHand(hand);
            if (!isPlayerTracker(stack) || !player.isSneaking()) return ActionResult.PASS;

            var gui = new SimpleGui(ScreenHandlerType.GENERIC_9X1, player, false);
            gui.setTitle(Text.literal("Select a Player to Track").withColor(Colors.CYAN));

            List<ServerPlayerEntity> players = world.getServer().getPlayerManager().getPlayerList();
            for (int i = 0; i < players.size(); i++) {
                PlayerEntity worldPlayer = players.get(i);
                gui.setSlot(i, new GuiElementBuilder(Items.PLAYER_HEAD)
                        .setSkullOwner(new GameProfile(worldPlayer.getUuid(), worldPlayer.getName().getString()), worldPlayer.getEntityWorld().getServer())
                        .setName(Text.literal(worldPlayer.getDisplayName().getString()))
                        .addLoreLine(Text.literal("Click to track %s".formatted(worldPlayer.getName().getString())).withColor(Colors.PURPLE))
                        .setCallback((index, clickType, actionType) -> {
                            player.sendMessage(Text.literal("Now tracking %s".formatted(worldPlayer.getDisplayName().getString())).withColor(Colors.CYAN), false);

                            stack.set(DataComponentTypes.LORE, new LoreComponent(List.of(Text.literal("Tracking %s".formatted(worldPlayer.getDisplayName().getString())).withColor(Colors.PURPLE))));

                            var data = new NbtCompound();
                            data.putString("uuid", worldPlayer.getUuid().toString());
                            stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(data));

                            trackPlayer(worldPlayer, player, stack, true);

                            gui.close();
                        })
                );
            }

            gui.open();

            return ActionResult.CONSUME;
        });
    }

    private ActionResult trackPlayer(PlayerEntity trackedPlayer, PlayerEntity sourcePlayer, ItemStack tracker) {
        return trackPlayer(trackedPlayer, sourcePlayer, tracker, false);
    }

    private ActionResult trackPlayer(PlayerEntity trackedPlayer, PlayerEntity sourcePlayer, ItemStack tracker, boolean justTracked) {
        if (trackedPlayer == null) {
            sourcePlayer.sendMessage(Text.literal("The tracked player is not online").withColor(Colors.LIGHT_RED), false);
            return ActionResult.FAIL;
        }

        BlockPos trackedPlayerPos;

        var differentDimension = trackedPlayer.getEntityWorld().getDimension() != sourcePlayer.getEntityWorld().getDimension();

        if (differentDimension) {
            if (playerTrackInfo.containsKey(trackedPlayer.getUuid())) {
                BlockPos lastKnownPos = null;
                if (sourcePlayer.getEntityWorld().getDimensionEntry().matchesId(Identifier.of("minecraft:overworld"))) {
                    lastKnownPos = playerTrackInfo.get(trackedPlayer.getUuid()).lastOverworldPos;
//                    LOGGER.info("Source player in overworld, returning last overworld position %s".formatted(lastKnownPos));
                } else if (sourcePlayer.getEntityWorld().getDimensionEntry().matchesId(Identifier.of("minecraft:the_nether"))) {
                    lastKnownPos = playerTrackInfo.get(trackedPlayer.getUuid()).lastNetherPos;
//                    LOGGER.info("Source player in nether, returning last nether position %s".formatted(lastKnownPos));
                }
                trackedPlayerPos = lastKnownPos;
            } else {
                sourcePlayer.sendMessage(Text.literal("%s is in a different dimension, last position unknown".formatted(trackedPlayer.getDisplayName().getString())).withColor(Colors.LIGHT_RED), true);
                return ActionResult.CONSUME;
            }
        } else {
            trackedPlayerPos = trackedPlayer.getBlockPos();
        }

        if (differentDimension) {
            sourcePlayer.sendMessage(Text.literal("%s is in a different dimension, tracking last location".formatted(trackedPlayer.getDisplayName().getString())).withColor(Colors.YELLOW), true);
        } else {
            sourcePlayer.sendMessage(Text.literal("Tracking %s".formatted(trackedPlayer.getDisplayName().getString())).withColor(Colors.GREEN), true);
        }


        var position = new GlobalPos(sourcePlayer.getEntityWorld().getRegistryKey(), trackedPlayerPos);
        tracker.set(DataComponentTypes.LODESTONE_TRACKER, new LodestoneTrackerComponent(Optional.of(position), false));

        return ActionResult.CONSUME;
    }

    private boolean isPlayerTracker(@NotNull ItemStack stack) {
        return stack.getItem() == Items.COMPASS
                && stack.get(DataComponentTypes.RARITY).equals(Rarity.EPIC)
                && stack.get(DataComponentTypes.CUSTOM_NAME).equals(TRACKER_NAME);
    }

    private @Nullable ItemStack getTracker(PlayerEntity player) {
        for (ItemStack stack : player.getInventory().getMainStacks()) {
            if (isPlayerTracker(stack)) return stack;
        }
        return null;
    }
}

