/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.aimbot.autobow.enshuu;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Zero-dependency client for Enshuu-Neo's `inference_service.py` (v1 Little-Endian binary protocol).
 */
public final class EnshuuInferenceClient implements Closeable {

    public static final int PROTOCOL_VERSION = 1;
    public static final int DEFAULT_PORT = 19420;

    public static final int BEV_SIZE = 41;
    public static final int BEV_CELLS = BEV_SIZE * BEV_SIZE; // 1681
    public static final int VOXEL_Z = 13;
    public static final int VOXEL_Y = 9;
    public static final int VOXEL_X = 13;
    public static final int VOXEL_CELLS = VOXEL_Z * VOXEL_Y * VOXEL_X; // 1521
    public static final int NUM_MODES = 6;
    public static final int NUM_WAYPOINTS = 22;
    public static final int NUM_BEHAVIORS = 6;
    public static final int NUM_ACTIONS = 7;

    public static final float[] FUTURE_DT_SEC = {
        0.10f, 0.20f, 0.30f, 0.40f, 0.50f, 0.60f, 0.70f, 0.80f, 0.90f, 1.00f,
        1.25f, 1.50f, 1.75f, 2.00f, 2.25f, 2.50f, 2.75f, 3.00f, 3.50f, 4.00f, 4.50f, 5.00f
    };

    // PlayerTick state_bits flags
    public static final int BIT_ON_GROUND = 1 << 0;
    public static final int BIT_SNEAKING = 1 << 1;
    public static final int BIT_SPRINTING = 1 << 2;
    public static final int BIT_USING_ITEM = 1 << 3;
    public static final int BIT_SWINGING = 1 << 4;
    public static final int BIT_WAS_HIT = 1 << 5;
    public static final int BIT_DID_PLACE_BLOCK = 1 << 6;
    public static final int BIT_RECORDING_PLAYER = 1 << 7;
    public static final int BIT_EFFECT_SPEED = 1 << 8;
    public static final int BIT_EFFECT_SLOWNESS = 1 << 9;
    public static final int BIT_EFFECT_JUMP_BOOST = 1 << 10;

    // Request flags
    public static final int FLAG_MAPS_PRE_ROTATED = 0x0001;

    // Entity types
    public static final int ENT_ARROW = 2;
    public static final int ENT_ENDER_PEARL = 3;
    public static final int ENT_POTION = 4;
    public static final int ENT_THROWABLE = 5;
    public static final int ENT_ITEM_RESOURCE = 6;
    public static final int ENT_ITEM_EQUIP = 7;

    // Wire message codes
    private static final byte MSG_PING = 1;
    private static final byte MSG_RESET = 2;
    private static final byte MSG_NOTIFY_SHOT = 3;
    private static final byte MSG_PREDICT = 4;
    private static final byte MSG_DECIDE = 5;
    private static final byte MSG_PREDICT_AND_DECIDE = 6;

    private static final int RESP_PONG = 0x81;
    private static final int RESP_ACK = 0x82;
    private static final int RESP_PREDICT = 0x84;
    private static final int RESP_DECIDE = 0x85;
    private static final int RESP_PREDICT_AND_DECIDE = 0x86;
    private static final int RESP_ERROR = 0xFF;

    private static final byte[] MAGIC = {'E', 'N', 'S', 'H'};
    private static final int HEADER_BYTES = 16;
    private static final int PLAYER_TICK_BYTES = 52;
    private static final int ENTITY_TICK_BYTES = 49;
    private static final int TARGET_MAP_HDR_BYTES = 8;
    private static final int TARGET_MAP_TOTAL_BYTES =
        TARGET_MAP_HDR_BYTES + BEV_CELLS * 2 + BEV_CELLS * 2 + BEV_CELLS * 2 + VOXEL_CELLS;
    private static final int DECISION_QUERY_BYTES = 32;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 1500;

    // ------------------------------------------------------------------------
    // Immutable Wire DTO Records
    // ------------------------------------------------------------------------

    public record PlayerTick(
        int playerId,
        double posX,
        double posY,
        double posZ,
        float yawDeg,
        float pitchDeg,
        float swingProgress,
        float hurtTime,
        float armorPoints,
        int stateBits,
        int mainHandCat,
        int offHandCat
    ) {}

    public record EntityTick(
        int entityId,
        int entityType,
        double posX,
        double posY,
        double posZ,
        float velX,
        float velY,
        float velZ,
        float yawDeg,
        float pitchDeg
    ) {}

    public record TickFrame(
        int tick,
        List<PlayerTick> players,
        List<EntityTick> entities
    ) {}

    public record TargetMapInput(
        int targetId,
        int gamemode,
        short[] floorMapI16,   // length 1681 [41*41], fixed-point round(dy * 256)
        short[] ceilMapI16,    // length 1681 [41*41], fixed-point round(dy * 256)
        byte[] poiMapU8,       // length 1681 [41*41]
        byte[] bevFlagsU8,     // length 1681 [41*41]
        byte[] voxelGridU8     // length 1521 [13*9*13]
    ) {
        public TargetMapInput {
            if (floorMapI16.length != BEV_CELLS) throw new IllegalArgumentException("floorMapI16 must be length 1681");
            if (ceilMapI16.length != BEV_CELLS) throw new IllegalArgumentException("ceilMapI16 must be length 1681");
            if (poiMapU8.length != BEV_CELLS) throw new IllegalArgumentException("poiMapU8 must be length 1681");
            if (bevFlagsU8.length != BEV_CELLS) throw new IllegalArgumentException("bevFlagsU8 must be length 1681");
            if (voxelGridU8.length != VOXEL_CELLS) throw new IllegalArgumentException("voxelGridU8 must be length 1521");
        }
    }

    public record DecisionQuery(
        int targetId,
        float deltaTImpact,
        float rayDirX,
        float rayDirY,
        float rayDirZ,
        float bowCooldownSec,
        float missPenalty,
        boolean deterministic
    ) {
        public DecisionQuery(
            int targetId,
            float deltaTImpact,
            float rayDirX,
            float rayDirY,
            float rayDirZ,
            float bowCooldownSec,
            float missPenalty
        ) {
            this(targetId, deltaTImpact, rayDirX, rayDirY, rayDirZ, bowCooldownSec, missPenalty, true);
        }
    }

    public record PongInfo(
        int protocolVersion,
        boolean cudaActive,
        boolean decisionLoaded,
        int historyTokens,
        int futureWaypoints,
        int numModes,
        int maxBatch,
        long trackedPlayers,
        long trackedEntities
    ) {}

    public record PredictionResult(
        int targetId,
        boolean valid,
        int yawSector,
        int historyTicks,
        float anchorYawRad,
        double anchorX,
        double anchorY,
        double anchorZ,
        float[] trajsWorldOffset, // [6 * 22 * 3]
        float[] sigmasWorld,      // [6 * 22 * 3]
        float[] rhosWorld,        // [6 * 22]
        float[] modeProbs,        // [6]
        float[] behaviorProbs     // [6]
    ) {
        /** Number of trajectory modes K in this prediction. */
        public int numModes() {
            return modeProbs.length;
        }

        /**
         * Linearly interpolate world displacement (dx, dy, dz) from anchor position for mode k in 0..(K-1).
         * Smoothly interpolates from (0, 0, 0) at dtSec=0 to waypoint 0 at dtSec=0.10 s, then across [0.10, 5.0] s.
         */
        public double[] interpolateModeOffset(int mode, double dtSec) {
            if (dtSec <= 0.0) {
                return new double[]{0.0, 0.0, 0.0};
            }
            int safeMode = Math.max(0, Math.min(modeProbs.length - 1, mode));
            double firstT = FUTURE_DT_SEC[0];
            if (dtSec < firstT) {
                double alpha = dtSec / firstT;
                int base0 = (safeMode * NUM_WAYPOINTS) * 3;
                return new double[]{
                    alpha * trajsWorldOffset[base0],
                    alpha * trajsWorldOffset[base0 + 1],
                    alpha * trajsWorldOffset[base0 + 2]
                };
            }

            double clamped = Math.min(FUTURE_DT_SEC[NUM_WAYPOINTS - 1], dtSec);
            int hi = 1;
            while (hi < NUM_WAYPOINTS - 1 && FUTURE_DT_SEC[hi] <= clamped) {
                hi++;
            }
            int lo = hi - 1;
            double tLo = FUTURE_DT_SEC[lo];
            double tHi = FUTURE_DT_SEC[hi];
            double alpha = (clamped - tLo) / Math.max(1e-6, tHi - tLo);
            int baseLo = (safeMode * NUM_WAYPOINTS + lo) * 3;
            int baseHi = (safeMode * NUM_WAYPOINTS + hi) * 3;
            return new double[]{
                (1.0 - alpha) * trajsWorldOffset[baseLo] + alpha * trajsWorldOffset[baseHi],
                (1.0 - alpha) * trajsWorldOffset[baseLo + 1] + alpha * trajsWorldOffset[baseHi + 1],
                (1.0 - alpha) * trajsWorldOffset[baseLo + 2] + alpha * trajsWorldOffset[baseHi + 2]
            };
        }

        /** Linearly interpolate world feet position (x, y, z) for mode k in 0..5 at `dtSec` in [0.0, 5.0]. */
        public double[] interpolateModeWorldPos(int mode, double dtSec) {
            double[] off = interpolateModeOffset(mode, dtSec);
            return new double[]{anchorX + off[0], anchorY + off[1], anchorZ + off[2]};
        }

        /** Top probability mode index in 0..(K-1). */
        public int topMode() {
            int best = 0;
            for (int k = 1; k < modeProbs.length; k++) {
                if (modeProbs[k] > modeProbs[best]) best = k;
            }
            return best;
        }
    }

    public record DecisionResult(
        int targetId,
        boolean valid,
        int action,               // 0=WAIT, 1..6=SHOOT(mode = action-1)
        int bestMode,             // 0..5
        int histSnapshots,        // 1..8
        float value,
        double aimPosX,
        double aimPosY,
        double aimPosZ,
        float[] modeAimOffsets,   // [6 * 3]
        float[] pHit,             // [6]
        float[] analyticPHit,     // [6]
        float[] actionProbs       // [7]
    ) {
        public boolean shouldShoot() {
            return valid && action > 0;
        }

        public int selectedShootMode() {
            return action > 0 ? action - 1 : bestMode;
        }
    }

    public record PredictResponse(long serverInferUs, List<PredictionResult> predictions) {}
    public record DecideResponse(long serverInferUs, List<DecisionResult> decisions) {}
    public record PredictAndDecideResponse(
        long serverInferUs,
        List<PredictionResult> predictions,
        List<DecisionResult> decisions
    ) {}

    /** Helper buffer accumulating 20 Hz ticks for 250 ms (5-tick) bundles. */
    public static final class TickBuffer {
        private final int maxBufferedFrames;
        private final List<TickFrame> frames = new ArrayList<>(16);

        public TickBuffer() {
            this(20);
        }

        public TickBuffer(int maxBufferedFrames) {
            this.maxBufferedFrames = Math.max(1, maxBufferedFrames);
        }

        public synchronized void addFrame(int tick, List<PlayerTick> players, List<EntityTick> entities) {
            if (frames.size() >= maxBufferedFrames) {
                frames.remove(0);
            }
            frames.add(new TickFrame(tick, players, entities));
        }

        public synchronized int size() {
            return frames.size();
        }

        public synchronized List<TickFrame> drainFrames() {
            if (frames.isEmpty()) return List.of();
            List<TickFrame> out = new ArrayList<>(frames);
            frames.clear();
            return out;
        }

        public synchronized void clear() {
            frames.clear();
        }
    }

    // ------------------------------------------------------------------------
    // Connection & Transport Lifecycle
    // ------------------------------------------------------------------------

    private final SocketChannel channel;
    private final Object ioLock = new Object();
    private final AtomicInteger reqSeq = new AtomicInteger(0);
    private final TickBuffer tickBuffer = new TickBuffer();
    private final ExecutorService asyncPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "enshuu-inference-rpc");
        t.setDaemon(true);
        return t;
    });

    private ByteBuffer sendBuf = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.LITTLE_ENDIAN);
    private final ByteBuffer recvHdr = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
    private volatile int numModes = NUM_MODES;

    private EnshuuInferenceClient(SocketChannel channel) {
        this.channel = channel;
    }

    public static EnshuuInferenceClient connectTcp(String host, int port) throws IOException {
        return connectTcp(host, port, DEFAULT_CONNECT_TIMEOUT_MS);
    }

    public static EnshuuInferenceClient connectTcp(String host, int port, int connectTimeoutMs) throws IOException {
        SocketChannel ch = SocketChannel.open();
        try {
            ch.configureBlocking(true);
            ch.setOption(StandardSocketOptions.TCP_NODELAY, true);
            ch.socket().connect(new InetSocketAddress(host, port), connectTimeoutMs);
            return new EnshuuInferenceClient(ch);
        } catch (IOException | RuntimeException e) {
            try {
                ch.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    public static EnshuuInferenceClient connectUnix(Path socketPath) throws IOException {
        SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX);
        try {
            ch.configureBlocking(true);
            ch.connect(UnixDomainSocketAddress.of(socketPath));
            return new EnshuuInferenceClient(ch);
        } catch (IOException | RuntimeException e) {
            try {
                ch.close();
            } catch (IOException ignored) {
            }
            throw e;
        }
    }

    public TickBuffer tickBuffer() {
        return tickBuffer;
    }

    public boolean isOpen() {
        return channel.isOpen();
    }

    public int numModes() {
        return numModes;
    }

    @Override
    public void close() throws IOException {
        asyncPool.shutdownNow();
        channel.close();
    }

    // ------------------------------------------------------------------------
    // High-Level Synchronous RPCs
    // ------------------------------------------------------------------------

    public PongInfo ping() throws IOException {
        ByteBuffer pay = rpc(MSG_PING, 0, ensureSendCapacity(0));
        int proto = pay.get() & 0xFF;
        boolean cuda = (pay.get() & 0xFF) != 0;
        boolean dec = (pay.get() & 0xFF) != 0;
        int hTok = pay.get() & 0xFF;
        int futW = pay.get() & 0xFF;
        int nModes = pay.get() & 0xFF;
        if (nModes > 0) {
            this.numModes = nModes;
        }
        int maxB = pay.getShort() & 0xFFFF;
        long trP = Integer.toUnsignedLong(pay.getInt());
        long trE = Integer.toUnsignedLong(pay.getInt());
        return new PongInfo(proto, cuda, dec, hTok, futW, nModes, maxB, trP, trE);
    }

    public void reset(int targetId) throws IOException {
        ByteBuffer buf = ensureSendCapacity(4);
        buf.putInt(targetId);
        rpc(MSG_RESET, 0, buf);
    }

    public void notifyShot(int tick, int targetId) throws IOException {
        ByteBuffer buf = ensureSendCapacity(8);
        buf.putInt(tick);
        buf.putInt(targetId);
        rpc(MSG_NOTIFY_SHOT, 0, buf);
    }

    public PredictResponse predict(
        List<TickFrame> frames,
        List<TargetMapInput> targetMaps,
        boolean mapsPreRotated
    ) throws IOException {
        int paySize = calcBundleBytes(frames) + 4 + targetMaps.size() * TARGET_MAP_TOTAL_BYTES;
        ByteBuffer buf = ensureSendCapacity(paySize);
        writeTickBundle(buf, frames);
        buf.putShort((short) targetMaps.size());
        buf.putShort((short) 0);
        for (TargetMapInput t : targetMaps) {
            writeTargetMap(buf, t);
        }
        int flags = mapsPreRotated ? FLAG_MAPS_PRE_ROTATED : 0;
        ByteBuffer resp = rpc(MSG_PREDICT, flags, buf);
        long inferUs = Integer.toUnsignedLong(resp.getInt());
        int count = resp.getShort() & 0xFFFF;
        resp.getShort(); // reserved
        List<PredictionResult> preds = readPredictions(resp, count, numModes);
        return new PredictResponse(inferUs, preds);
    }

    public DecideResponse decide(int currentTick, List<DecisionQuery> queries) throws IOException {
        int paySize = 8 + queries.size() * DECISION_QUERY_BYTES;
        ByteBuffer buf = ensureSendCapacity(paySize);
        buf.putInt(currentTick);
        buf.putShort((short) queries.size());
        buf.putShort((short) 0);
        for (DecisionQuery q : queries) {
            writeDecisionQuery(buf, q);
        }
        ByteBuffer resp = rpc(MSG_DECIDE, 0, buf);
        long inferUs = Integer.toUnsignedLong(resp.getInt());
        int count = resp.getShort() & 0xFFFF;
        resp.getShort(); // reserved
        List<DecisionResult> decs = readDecisions(resp, count, numModes);
        return new DecideResponse(inferUs, decs);
    }

    public PredictAndDecideResponse predictAndDecide(
        List<TickFrame> frames,
        List<TargetMapInput> targetMaps,
        List<DecisionQuery> queries,
        boolean mapsPreRotated
    ) throws IOException {
        if (targetMaps.size() != queries.size()) {
            throw new IllegalArgumentException("targetMaps and queries must have matching size");
        }
        int paySize = calcBundleBytes(frames) + 4
            + targetMaps.size() * (TARGET_MAP_TOTAL_BYTES + DECISION_QUERY_BYTES);
        ByteBuffer buf = ensureSendCapacity(paySize);
        writeTickBundle(buf, frames);
        buf.putShort((short) targetMaps.size());
        buf.putShort((short) 0);
        for (TargetMapInput t : targetMaps) {
            writeTargetMap(buf, t);
        }
        for (DecisionQuery q : queries) {
            writeDecisionQuery(buf, q);
        }
        int flags = mapsPreRotated ? FLAG_MAPS_PRE_ROTATED : 0;
        ByteBuffer resp = rpc(MSG_PREDICT_AND_DECIDE, flags, buf);
        long inferUs = Integer.toUnsignedLong(resp.getInt());
        int count = resp.getShort() & 0xFFFF;
        resp.getShort(); // reserved
        List<PredictionResult> preds = readPredictions(resp, count, numModes);
        List<DecisionResult> decs = readDecisions(resp, count, numModes);
        return new PredictAndDecideResponse(inferUs, preds, decs);
    }

    public CompletableFuture<PredictResponse> predictAsync(
        List<TickFrame> frames,
        List<TargetMapInput> targetMaps,
        boolean mapsPreRotated
    ) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return predict(frames, targetMaps, mapsPreRotated);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, asyncPool);
    }

    public CompletableFuture<DecideResponse> decideAsync(int currentTick, List<DecisionQuery> queries) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return decide(currentTick, queries);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, asyncPool);
    }

    public CompletableFuture<PredictAndDecideResponse> predictAndDecideAsync(
        List<TickFrame> frames,
        List<TargetMapInput> targetMaps,
        List<DecisionQuery> queries,
        boolean mapsPreRotated
    ) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return predictAndDecide(frames, targetMaps, queries, mapsPreRotated);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }, asyncPool);
    }

    // ------------------------------------------------------------------------
    // Wire Encoding / Decoding Internals
    // ------------------------------------------------------------------------

    private ByteBuffer ensureSendCapacity(int payloadBytes) {
        int needed = HEADER_BYTES + payloadBytes;
        if (sendBuf.capacity() < needed) {
            int nextCap = Math.max(needed, sendBuf.capacity() * 2);
            sendBuf = ByteBuffer.allocateDirect(nextCap).order(ByteOrder.LITTLE_ENDIAN);
        }
        sendBuf.clear();
        sendBuf.position(HEADER_BYTES);
        return sendBuf;
    }

    private ByteBuffer rpc(byte msgType, int flags, ByteBuffer bufAfterPayload) throws IOException {
        synchronized (ioLock) {
            int payloadLen = bufAfterPayload.position() - HEADER_BYTES;
            int totalLen = bufAfterPayload.position();
            int reqId = reqSeq.incrementAndGet();

            bufAfterPayload.position(0);
            bufAfterPayload.put(MAGIC);
            bufAfterPayload.put((byte) PROTOCOL_VERSION);
            bufAfterPayload.put(msgType);
            bufAfterPayload.putShort((short) flags);
            bufAfterPayload.putInt(reqId);
            bufAfterPayload.putInt(payloadLen);
            bufAfterPayload.position(0);
            bufAfterPayload.limit(totalLen);

            while (bufAfterPayload.hasRemaining()) {
                channel.write(bufAfterPayload);
            }

            recvHdr.clear();
            readExact(recvHdr);
            recvHdr.flip();

            byte[] magic = new byte[4];
            recvHdr.get(magic);
            if (!Arrays.equals(magic, MAGIC)) {
                throw new IOException("Invalid response magic header");
            }
            int ver = recvHdr.get() & 0xFF;
            if (ver != PROTOCOL_VERSION) {
                throw new IOException("Unsupported response protocol version: " + ver);
            }
            int respType = recvHdr.get() & 0xFF;
            recvHdr.getShort(); // flags
            int respReqId = recvHdr.getInt();
            if (respReqId != reqId) {
                throw new IOException("Mismatched response reqId: expected " + reqId + ", got " + respReqId);
            }
            int respLen = recvHdr.getInt();
            if (respLen < 0 || respLen > 64 * 1024 * 1024) {
                throw new IOException("Invalid response payload size: " + respLen);
            }
            ByteBuffer payBuf = ByteBuffer.allocate(respLen).order(ByteOrder.LITTLE_ENDIAN);
            readExact(payBuf);
            payBuf.flip();

            if (respType == RESP_ERROR) {
                String msg = StandardCharsets.UTF_8.decode(payBuf).toString();
                throw new IOException("Inference server error: " + msg);
            }
            return payBuf;
        }
    }

    private void readExact(ByteBuffer dst) throws IOException {
        while (dst.hasRemaining()) {
            int n = channel.read(dst);
            if (n < 0) {
                throw new EOFException("Connection closed by inference server");
            }
        }
    }

    private static int calcBundleBytes(List<TickFrame> frames) {
        int total = 4;
        for (TickFrame f : frames) {
            total += 8 + f.players().size() * PLAYER_TICK_BYTES + f.entities().size() * ENTITY_TICK_BYTES;
        }
        return total;
    }

    private static void writeTickBundle(ByteBuffer buf, List<TickFrame> frames) {
        buf.putShort((short) frames.size());
        buf.putShort((short) 0);
        for (TickFrame fr : frames) {
            buf.putInt(fr.tick());
            buf.putShort((short) fr.players().size());
            buf.putShort((short) fr.entities().size());
            for (PlayerTick p : fr.players()) {
                buf.putInt(p.playerId());
                buf.putDouble(p.posX());
                buf.putDouble(p.posY());
                buf.putDouble(p.posZ());
                buf.putFloat(p.yawDeg());
                buf.putFloat(p.pitchDeg());
                buf.putFloat(p.swingProgress());
                buf.putFloat(p.hurtTime());
                buf.putFloat(p.armorPoints());
                buf.putShort((short) p.stateBits());
                buf.put((byte) p.mainHandCat());
                buf.put((byte) p.offHandCat());
            }
            for (EntityTick e : fr.entities()) {
                buf.putInt(e.entityId());
                buf.put((byte) e.entityType());
                buf.putDouble(e.posX());
                buf.putDouble(e.posY());
                buf.putDouble(e.posZ());
                buf.putFloat(e.velX());
                buf.putFloat(e.velY());
                buf.putFloat(e.velZ());
                buf.putFloat(e.yawDeg());
                buf.putFloat(e.pitchDeg());
            }
        }
    }

    private static void writeTargetMap(ByteBuffer buf, TargetMapInput t) {
        buf.putInt(t.targetId());
        buf.put((byte) t.gamemode());
        buf.put((byte) 0).put((byte) 0).put((byte) 0);
        for (int i = 0; i < BEV_CELLS; i++) buf.putShort(t.floorMapI16()[i]);
        for (int i = 0; i < BEV_CELLS; i++) buf.putShort(t.ceilMapI16()[i]);
        buf.put(t.poiMapU8(), 0, BEV_CELLS);
        buf.put(t.bevFlagsU8(), 0, BEV_CELLS);
        buf.put(t.voxelGridU8(), 0, VOXEL_CELLS);
    }

    private static void writeDecisionQuery(ByteBuffer buf, DecisionQuery q) {
        buf.putInt(q.targetId());
        buf.putFloat(q.deltaTImpact());
        buf.putFloat(q.rayDirX());
        buf.putFloat(q.rayDirY());
        buf.putFloat(q.rayDirZ());
        buf.putFloat(q.bowCooldownSec());
        buf.putFloat(q.missPenalty());
        buf.put((byte) (q.deterministic() ? 1 : 0));
        buf.put((byte) 0).put((byte) 0).put((byte) 0);
    }

    private static List<PredictionResult> readPredictions(ByteBuffer buf, int count, int numModes) {
        List<PredictionResult> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int tid = buf.getInt();
            boolean valid = (buf.get() & 0xFF) != 0;
            int sector = buf.get() & 0xFF;
            int histTicks = buf.getShort() & 0xFFFF;
            float ayaw = buf.getFloat();
            double ax = buf.getDouble();
            double ay = buf.getDouble();
            double az = buf.getDouble();

            float[] trajs = readFloats(buf, numModes * NUM_WAYPOINTS * 3);
            float[] sigmas = readFloats(buf, numModes * NUM_WAYPOINTS * 3);
            float[] rhos = readFloats(buf, numModes * NUM_WAYPOINTS);
            float[] mprobs = readFloats(buf, numModes);
            float[] bprobs = readFloats(buf, NUM_BEHAVIORS);

            list.add(new PredictionResult(
                tid, valid, sector, histTicks, ayaw, ax, ay, az,
                trajs, sigmas, rhos, mprobs, bprobs
            ));
        }
        return list;
    }

    private static List<DecisionResult> readDecisions(ByteBuffer buf, int count, int numModes) {
        List<DecisionResult> list = new ArrayList<>(count);
        int numActions = numModes + 1;
        for (int i = 0; i < count; i++) {
            int tid = buf.getInt();
            boolean valid = (buf.get() & 0xFF) != 0;
            int action = buf.get() & 0xFF;
            int bestMode = buf.get() & 0xFF;
            int histSnaps = buf.get() & 0xFF;
            float value = buf.getFloat();
            double aimX = buf.getDouble();
            double aimY = buf.getDouble();
            double aimZ = buf.getDouble();

            float[] offsets = readFloats(buf, numModes * 3);
            float[] pHit = readFloats(buf, numModes);
            float[] analyticPHit = readFloats(buf, numModes);
            float[] actionProbs = readFloats(buf, numActions);

            list.add(new DecisionResult(
                tid, valid, action, bestMode, histSnaps, value,
                aimX, aimY, aimZ, offsets, pHit, analyticPHit, actionProbs
            ));
        }
        return list;
    }

    private static float[] readFloats(ByteBuffer buf, int n) {
        float[] arr = new float[n];
        for (int i = 0; i < n; i++) {
            arr[i] = buf.getFloat();
        }
        return arr;
    }
}
