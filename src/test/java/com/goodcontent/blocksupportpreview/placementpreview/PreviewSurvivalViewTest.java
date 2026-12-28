package com.goodcontent.blocksupportpreview.placementpreview;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PreviewSurvivalViewTest {
    @Test void aChunkEdgeReadCannotReachTheWorldReader() {
        var target = new BlockPos(15, 64, 5);
        var reads = new ArrayList<BlockPos>();
        var view = new PreviewSurvivalView(null, target, pos -> new ChunkPos(pos).equals(new ChunkPos(target)),
                pos -> { reads.add(pos); return null; });
        assertFalse(view.rejects(level -> {
            level.getBlockState(target.below());
            level.getBlockState(target.east());
            return false;
        }));
        assertEquals(List.of(target.below()), reads);
    }

    @Test void onlyCompleteLocalEvaluationMayReject() {
        var target = new BlockPos(15, 64, 5);
        var reads = new ArrayList<BlockPos>();
        var view = new PreviewSurvivalView(null, target, pos -> true,
                pos -> { reads.add(pos); return null; });
        assertTrue(view.rejects(level -> { level.getBlockState(target.east()); return false; }));
        assertEquals(List.of(target.east()), reads);
        assertFalse(view.rejects(level -> {
            try { level.getBlockState(target.east(3)); }
            catch (RuntimeException ignored) { return false; }
            fail("out-of-scope read reached world");
            return true;
        }));
        assertEquals(List.of(target.east()), reads);
    }

    @Test void callbackCannotRequestAChunkEvenIfItIsResident() {
        var view = new PreviewSurvivalView(null, BlockPos.ZERO, pos -> true, pos -> fail("unexpected read"));
        assertFalse(view.rejects(level -> level.getChunk(0, 0, ChunkStatus.FULL, true) != null));
    }
}
