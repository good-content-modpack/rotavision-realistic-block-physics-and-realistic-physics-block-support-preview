package com.goodcontent.blocksupportpreview.placementpreview;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

final class PreviewHit {
    private static final double HIT_EPSILON = 1.0E-3;

    private PreviewHit() {}

    static boolean valid(BlockHitResult hit, Vec3 eye, double reach) {
        if (hit.getType() != HitResult.Type.BLOCK || !Double.isFinite(reach) || reach <= 0) return false;
        Vec3 point = hit.getLocation();
        BlockPos clicked = hit.getBlockPos();
        double distance = eye.distanceToSqr(point);
        return inside(point.x - clicked.getX()) && inside(point.y - clicked.getY()) && inside(point.z - clicked.getZ())
                && Double.isFinite(distance) && distance <= reach * reach;
    }

    private static boolean inside(double relative) {
        return relative >= -HIT_EPSILON && relative <= 1.0 + HIT_EPSILON;
    }

    // The small square can span at most two chunks per axis: its corners witness the entire footprint.
    static boolean neighborhoodLoaded(BlockPos center, Predicate<BlockPos> loaded) {
        final int radius = 2;
        return loaded.test(center.offset(-radius, 0, -radius)) && loaded.test(center.offset(-radius, 0, radius))
                && loaded.test(center.offset(radius, 0, -radius)) && loaded.test(center.offset(radius, 0, radius));
    }
}
