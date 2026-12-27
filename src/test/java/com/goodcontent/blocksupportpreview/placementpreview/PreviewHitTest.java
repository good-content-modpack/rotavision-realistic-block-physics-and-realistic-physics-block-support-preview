package com.goodcontent.blocksupportpreview.placementpreview;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class PreviewHitTest {
    @Test void acceptsNearConsistentHitIncludingFloatToleranceButRejectsInvalidGeometry() {
        var clicked = new BlockPos(-2, 64, -8);
        var eye = new Vec3(-1.5, 65.5, -10.5);
        var hit = new Vec3(-1.5, 64.5, -8.00001);
        assertTrue(PreviewHit.valid(new BlockHitResult(hit, Direction.NORTH, clicked, false), eye, 4.5));
        assertFalse(PreviewHit.valid(new BlockHitResult(hit, Direction.NORTH, clicked, false), eye, 1));
        assertFalse(PreviewHit.valid(new BlockHitResult(hit, Direction.NORTH, clicked.east(), false), eye, 4.5));
        assertFalse(PreviewHit.valid(new BlockHitResult(new Vec3(Double.NaN, hit.y, hit.z),
                Direction.NORTH, clicked, false), eye, 4.5));
        assertFalse(PreviewHit.valid(BlockHitResult.miss(hit, Direction.NORTH, clicked), eye, 4.5));
    }

    @Test void localFootprintNeedsEveryNeighborChunkAtANegativeCorner() {
        var center = new BlockPos(-16, 64, -1);
        var required = Set.of(new ChunkPos(-2, -1), new ChunkPos(-1, -1), new ChunkPos(-2, 0), new ChunkPos(-1, 0));
        assertTrue(PreviewHit.neighborhoodLoaded(center, pos -> required.contains(new ChunkPos(pos))));
        for (var missing : required) {
            assertFalse(PreviewHit.neighborhoodLoaded(center, pos -> !missing.equals(new ChunkPos(pos))));
        }
    }
}
