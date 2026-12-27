package com.goodcontent.blocksupportpreview.placementpreview;

import com.goodcontent.blocksupportpreview.ModMain;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

public final class SupportPreviewNetwork {
    // PROHIBITED extends the wire enum: fail the handshake with older clients instead
    // of decoding an out-of-range ordinal and dropping the connection mid-play.
    private static final String PROTOCOL = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ModMain.MOD_ID, "support_preview"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals);
    private static final PreviewRequestBudget<Connection> REQUEST_BUDGET = new PreviewRequestBudget<>();
    private static boolean initialized;

    private SupportPreviewNetwork() {
    }

    public static synchronized void initialize() {
        if (initialized) {
            return;
        }
        initialized = true;
        CHANNEL.messageBuilder(SupportPreviewRequest.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SupportPreviewRequest::encode)
                .decoder(SupportPreviewRequest::decode)
                .consumerNetworkThread(SupportPreviewNetwork::handleRequest)
                .add();
        CHANNEL.messageBuilder(SupportPreviewResponse.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SupportPreviewResponse::encode)
                .decoder(SupportPreviewResponse::decode)
                .consumerMainThread(SupportPreviewNetwork::handleResponse)
                .add();
    }

    public static void sendToServer(final SupportPreviewRequest request) {
        CHANNEL.sendToServer(request);
    }

    private static void handleRequest(
            final SupportPreviewRequest request,
            final Supplier<NetworkEvent.Context> contextSupplier
    ) {
        final NetworkEvent.Context context = contextSupplier.get();
        context.setPacketHandled(true);
        final ServerPlayer sender = context.getSender();
        final Connection connection = context.getNetworkManager();
        if (sender == null || !REQUEST_BUDGET.tryAcquire(connection, System.nanoTime() / 1_000_000L)) return;
        try {
            context.enqueueWork(() -> {
                if (sender.isRemoved() || sender.hasDisconnected()) return;
                final SupportPreviewResponse response = SupportPreviewServer.evaluate(sender, request);
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), response);
            }).whenComplete((ignored, failure) -> REQUEST_BUDGET.finish(connection));
        } catch (RuntimeException | Error schedulingFailure) {
            REQUEST_BUDGET.finish(connection);
            throw schedulingFailure;
        }
    }

    private static void handleResponse(
            final SupportPreviewResponse response,
            final Supplier<NetworkEvent.Context> contextSupplier
    ) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                Minecraft.getInstance().execute(() -> SupportPreviewClient.accept(response)));
    }
}
