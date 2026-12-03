package com.example.aicompanion;

import com.example.aicompanion.entity.AutonomousCompanionEntity;
import com.example.aicompanion.entity.AutonomousCompanionEntity.AiMode;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.Comparator;

public class AICompanionMod implements ModInitializer {
    public static final String MOD_ID = "aicompanion";

    public static final EntityType<AutonomousCompanionEntity> COMPANION = Registry.register(
            Registries.ENTITY_TYPE,
            Identifier.of(MOD_ID, "companion"),
            FabricEntityTypeBuilder.create(SpawnGroup.CREATURE, AutonomousCompanionEntity::new)
                    .dimensions(EntityDimensions.fixed(0.6F, 1.8F))
                    .trackRangeBlocks(12)
                    .trackedUpdateRate(2)
                    .build()
    );

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(COMPANION, AutonomousCompanionEntity.createAttributes());
        registerCommands();
    }

    private static void registerCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("aiplayer")
                        .then(CommandManager.literal("spawn").executes(context -> {
                            ServerPlayerEntity player = context.getSource().getPlayerOrThrow();
                            AutonomousCompanionEntity companion = COMPANION.spawn(
                                    player.getServerWorld(),
                                    player.getBlockPos().offset(player.getHorizontalFacing()),
                                    SpawnReason.COMMAND
                            );
                            if (companion == null) {
                                context.getSource().sendError(Text.literal("Не удалось создать AI Player."));
                                return 0;
                            }

                            companion.setOwner(player);
                            companion.setCustomName(Text.literal("AI Player"));
                            companion.setCustomNameVisible(true);
                            context.getSource().sendFeedback(() -> Text.literal(
                                    "AI Player создан. Он сам исследует мир, собирает древесину и строит укрытие."
                            ), false);
                            return 1;
                        }))
                        .then(CommandManager.literal("stop").executes(context -> changePause(context.getSource().getPlayerOrThrow(), true)))
                        .then(CommandManager.literal("resume").executes(context -> changePause(context.getSource().getPlayerOrThrow(), false)))
                        .then(CommandManager.literal("status").executes(context -> showStatus(context.getSource().getPlayerOrThrow())))
                        .then(CommandManager.literal("mode")
                                .then(CommandManager.literal("auto").executes(context -> changeMode(context.getSource().getPlayerOrThrow(), AiMode.AUTO)))
                                .then(CommandManager.literal("explore").executes(context -> changeMode(context.getSource().getPlayerOrThrow(), AiMode.EXPLORE)))
                                .then(CommandManager.literal("gather").executes(context -> changeMode(context.getSource().getPlayerOrThrow(), AiMode.GATHER)))
                                .then(CommandManager.literal("build").executes(context -> changeMode(context.getSource().getPlayerOrThrow(), AiMode.BUILD)))
                        )
                )
        );
    }

    private static AutonomousCompanionEntity findCompanion(ServerPlayerEntity player) {
        return player.getServerWorld().getEntitiesByClass(
                        AutonomousCompanionEntity.class,
                        player.getBoundingBox().expand(128.0),
                        entity -> entity.isOwnedBy(player)
                ).stream()
                .min(Comparator.comparingDouble(entity -> player.squaredDistanceTo(entity)))
                .orElse(null);
    }

    private static int changePause(ServerPlayerEntity player, boolean paused) {
        AutonomousCompanionEntity companion = findCompanion(player);
        if (companion == null) {
            player.sendMessage(Text.literal("Рядом не найден твой AI Player. Создай его: /aiplayer spawn"), false);
            return 0;
        }
        companion.setPaused(paused);
        player.sendMessage(Text.literal(paused ? "AI Player остановлен." : "AI Player продолжил игру."), false);
        return 1;
    }

    private static int changeMode(ServerPlayerEntity player, AiMode mode) {
        AutonomousCompanionEntity companion = findCompanion(player);
        if (companion == null) {
            player.sendMessage(Text.literal("Рядом не найден твой AI Player. Создай его: /aiplayer spawn"), false);
            return 0;
        }
        companion.setAiMode(mode);
        player.sendMessage(Text.literal("Режим AI Player: " + mode.getDisplayName()), false);
        return 1;
    }

    private static int showStatus(ServerPlayerEntity player) {
        AutonomousCompanionEntity companion = findCompanion(player);
        if (companion == null) {
            player.sendMessage(Text.literal("AI Player не найден. Создай его: /aiplayer spawn"), false);
            return 0;
        }
        player.sendMessage(Text.literal(
                "AI Player | режим: " + companion.getAiMode().getDisplayName()
                        + " | состояние: " + (companion.isPaused() ? "пауза" : "играет")
                        + " | предметов в инвентаре: " + companion.getStoredItemCount()
        ), false);
        return 1;
    }
}
