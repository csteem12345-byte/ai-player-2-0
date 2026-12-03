package com.example.aicompanion.client;

import com.example.aicompanion.AICompanionMod;
import com.example.aicompanion.entity.AutonomousCompanionEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

public class AICompanionClient implements ClientModInitializer {
    private static final Identifier TEXTURE = Identifier.of(
            AICompanionMod.MOD_ID,
            "textures/entity/companion.png"
    );

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(AICompanionMod.COMPANION, context ->
                new MobEntityRenderer<AutonomousCompanionEntity, PlayerEntityModel<AutonomousCompanionEntity>>(
                        context,
                        new PlayerEntityModel<>(context.getPart(EntityModelLayers.PLAYER), false),
                        0.5F
                ) {
                    @Override
                    public Identifier getTexture(AutonomousCompanionEntity entity) {
                        return TEXTURE;
                    }
                }
        );
    }
}
