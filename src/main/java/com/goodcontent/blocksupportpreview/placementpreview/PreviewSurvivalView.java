package com.goodcontent.blocksupportpreview.placementpreview;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Fail open when a survival callback needs data beyond the bounded, resident preview. */
final class PreviewSurvivalView implements LevelReader {
    private static final class Unavailable extends RuntimeException {
        private Unavailable() { super(null, null, false, false); }
    }

    private final Level level;
    private final BlockPos target;
    private final Predicate<BlockPos> resident;
    private final Function<BlockPos, BlockState> reader;
    private boolean unknown;

    PreviewSurvivalView(Level level, BlockPos target) {
        this(level, target, level::hasChunkAt, level::getBlockState);
    }

    PreviewSurvivalView(Level level, BlockPos target, Predicate<BlockPos> resident,
                        Function<BlockPos, BlockState> reader) {
        this.level = level;
        this.target = target.immutable();
        this.resident = resident;
        this.reader = reader;
    }

    boolean rejects(Predicate<LevelReader> survival) {
        try {
            boolean survives = survival.test(this);
            return !unknown && !survives;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private Unavailable unavailable() {
        unknown = true;
        return new Unavailable();
    }

    private void requireResident(BlockPos pos) {
        if (Math.abs((long) pos.getX() - target.getX()) > 1
                || Math.abs((long) pos.getY() - target.getY()) > 1
                || Math.abs((long) pos.getZ() - target.getZ()) > 1
                || !resident.test(pos)) throw unavailable();
    }

    @Override public BlockState getBlockState(BlockPos pos) {
        requireResident(pos);
        return reader.apply(pos);
    }
    @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    @Override public int getBrightness(LightLayer layer, BlockPos pos) {
        requireResident(pos);
        return level.getBrightness(layer, pos);
    }
    @Override public int getRawBrightness(BlockPos pos, int skyDarken) {
        requireResident(pos);
        return level.getRawBrightness(pos, skyDarken);
    }
    @Override public boolean canSeeSky(BlockPos pos) {
        requireResident(pos);
        return level.canSeeSky(pos);
    }
    @Override public boolean hasChunk(int x, int z) { throw unavailable(); }
    @Override public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean load) { throw unavailable(); }
    @Override public BlockEntity getBlockEntity(BlockPos pos) { throw unavailable(); }
    @Override public LevelLightEngine getLightEngine() { throw unavailable(); }
    @Override public BiomeManager getBiomeManager() { throw unavailable(); }
    @Override public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) { throw unavailable(); }
    @Override public int getHeight(Heightmap.Types type, int x, int z) { throw unavailable(); }
    @Override public WorldBorder getWorldBorder() { throw unavailable(); }
    @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB bounds) { throw unavailable(); }
    @Override public int getSkyDarken() { return level.getSkyDarken(); }
    @Override public float getShade(Direction direction, boolean shade) { return level.getShade(direction, shade); }
    @Override public boolean isClientSide() { return level.isClientSide(); }
    @Override public int getSeaLevel() { return level.getSeaLevel(); }
    @Override public DimensionType dimensionType() { return level.dimensionType(); }
    @Override public RegistryAccess registryAccess() { return level.registryAccess(); }
    @Override public FeatureFlagSet enabledFeatures() { return level.enabledFeatures(); }
}
