package com.dklyntly.autoemc.scanner;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.storage.EmcEntryKey;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.crafting.Recipe;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Some valid mod recipes deliberately only implement network encoding, not JSON encoding. */
public final class RecipeFingerprint {
    private static final Set<String> diagnosed = ConcurrentHashMap.newKeySet();
    private RecipeFingerprint() {}

    public static String of(Recipe<?> recipe, RegistryAccess access) {
        Throwable jsonFailure;
        try {
            return "json:" + EmcEntryKey.canonical(Recipe.CODEC.encodeStart(
                    RegistryOps.create(JsonOps.INSTANCE, access), recipe).getOrThrow());
        } catch (RuntimeException | LinkageError unsupported) {
            jsonFailure = unsupported;
        }
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            // This is the complete recipe packet, including its registered serializer and components.
            Recipe.STREAM_CODEC.encode(buffer, recipe);
            byte[] encoded = new byte[buffer.readableBytes()];
            buffer.getBytes(buffer.readerIndex(), encoded);
            if (diagnosed.add(recipe.getClass().getName())) AutoEMC.LOGGER.info(
                    "Using network encoding for recipe fingerprint {}: JSON encoding is unavailable ({})",
                    recipe.getClass().getName(), jsonFailure.getMessage());
            return "network:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
        } catch (Exception | LinkageError networkFailure) {
            IllegalStateException failure = new IllegalStateException("Neither recipe encoding is available for "
                    + recipe.getClass().getName(), networkFailure);
            failure.addSuppressed(jsonFailure);
            throw failure;
        } finally {
            buffer.release();
        }
    }
}
