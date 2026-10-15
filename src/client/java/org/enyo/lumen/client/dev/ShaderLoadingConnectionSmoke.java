package org.enyo.lumen.client.dev;

import io.netty.channel.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.*;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.ShaderLoadingActivity;

/** Real local transport: replies must leave while the client/render thread is blocked. */
final class ShaderLoadingConnectionSmoke {
    static void verify(Minecraft client) {
        if (!ShaderLoadingActivity.active()) throw new AssertionError("Loading has no network protection");
        try {
            var connectionField = ClientCommonPacketListenerImpl.class.getDeclaredField("connection");
            connectionField.setAccessible(true);
            var connection = (Connection) connectionField.get(client.getConnection());
            var channelField = Connection.class.getDeclaredField("channel"); channelField.setAccessible(true);
            var channel = (Channel) channelField.get(connection);
            var replies = new CountDownLatch(2);
            var failure = new AtomicReference<Throwable>();
            var clientThread = Thread.currentThread();
            long challenge = 0x1234ABCDL;
            int pingId = 0x3456;
            channel.pipeline().addLast("lumen_loading_replies", new ChannelOutboundHandlerAdapter() {
                @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                    boolean expected = msg instanceof ServerboundKeepAlivePacket packet && packet.getId() == challenge
                        || msg instanceof ServerboundPongPacket pong && pong.getId() == pingId;
                    if (expected) {
                        if (Thread.currentThread() == clientThread) failure.set(new AssertionError("Reply waited for the client thread"));
                        replies.countDown();
                    }
                    super.write(ctx, msg, promise);
                }
            });
            try {
                var server = client.getSingleplayerServer();
                var uuid = client.player.getUUID();
                // Fabric's controlled server tick cannot execute queued server tasks while
                // this client test task blocks. Send through its live transport directly.
                var listener = server.getPlayerList().getPlayer(uuid).connection;
                var pending = ServerCommonPacketListenerImpl.class.getDeclaredField("keepAlivePending"); pending.setAccessible(true);
                var id = ServerCommonPacketListenerImpl.class.getDeclaredField("keepAliveChallenge"); id.setAccessible(true);
                var time = ServerCommonPacketListenerImpl.class.getDeclaredField("keepAliveTime"); time.setAccessible(true);
                id.setLong(listener, challenge); time.setLong(listener, net.minecraft.util.Util.getMillis()); pending.setBoolean(listener, true);
                listener.send(new ClientboundKeepAlivePacket(challenge));
                listener.send(new ClientboundPingPacket(pingId));
                // Simulate a slow native pipeline call. No GUI ticks or packet pumping can run here.
                if (!replies.await(3, TimeUnit.SECONDS)) throw new AssertionError("Liveness replies stalled behind shader compilation", failure.get());
                if (failure.get() != null) throw new AssertionError("Liveness reply failed", failure.get());
                if (!connection.isConnected()) throw new AssertionError("Connection dropped during compilation");
            } finally { channel.pipeline().remove("lumen_loading_replies"); }
            LumenClient.LOGGER.info("LUMEN_SHADER_LOADING: keep-alive and ping replied off-thread while client thread was blocked");
        } catch (ReflectiveOperationException | InterruptedException e) { throw new AssertionError(e); }
    }
}
