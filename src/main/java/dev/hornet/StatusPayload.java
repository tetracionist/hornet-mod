package dev.hornet;

import dev.hornet.core.Status;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Her status, sent to her friend's game if it has the client mod. A game without it never registers for
 * this message and is never sent one.
 */
public record StatusPayload(int entityId, Status status) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StatusPayload> TYPE =
            new CustomPacketPayload.Type<>(Compat.id("hornet", "status"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StatusPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                Status s = payload.status;
                buf.writeVarInt(payload.entityId);
                buf.writeFloat(s.health());
                buf.writeFloat(s.maxHealth());
                buf.writeVarInt(s.silk());
                buf.writeVarInt(s.maxSilk());
                buf.writeBoolean(s.staying());
            },
            buf -> new StatusPayload(buf.readVarInt(),
                    new Status(buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean())));

    @Override
    public CustomPacketPayload.Type<StatusPayload> type() {
        return TYPE;
    }
}
