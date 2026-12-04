package com.velorise.veinfarming;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class PlantingAlgorithmsTest {

    private static List<BlockPos> flatRect(int minX, int maxX, int minZ, int maxZ, int y) {
        List<BlockPos> list = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                list.add(new BlockPos(x, y, z));
            }
        }
        return list;
    }

    /**
     * Simulates enclosed containment: a water hole is only contained if all 4 horizontal
     * neighbors exist in the solid terrain set at the same Y (prevents spills on cliffs/slopes).
     */
    private static Predicate<BlockPos> enclosedIn(Set<BlockPos> solidPlane) {
        return pos -> solidPlane.contains(pos)
                && solidPlane.contains(pos.north())
                && solidPlane.contains(pos.south())
                && solidPlane.contains(pos.east())
                && solidPlane.contains(pos.west());
    }

    @Test
    void flat9x9FieldUsesSingleCenteredWaterHoleWithFullHydration() {
        List<BlockPos> field = flatRect(0, 8, 0, 8, 64);
        Set<BlockPos> solid = new HashSet<>(field);

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                field, new BlockPos(4, 64, 4), 10, 8, Collections.emptyList(), enclosedIn(solid)
        );

        assertEquals(1, holes.size(), "A flat 9x9 farm should need exactly 1 water hole");
        assertEquals(new BlockPos(4, 64, 4), holes.get(0));
        for (BlockPos pos : field) {
            assertTrue(PlantingAlgorithms.isHydratedByHoles(pos, holes),
                    "Every block in 9x9 field must be hydrated: " + pos);
        }
    }

    @Test
    void large18x18FieldRespectsSpacingAndHydratesEverything() {
        List<BlockPos> field = flatRect(0, 17, 0, 17, 64);
        // Extend solid border by 1 so outer farm blocks are still enclosed
        Set<BlockPos> solid = new HashSet<>(flatRect(-1, 18, -1, 18, 64));

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                field, new BlockPos(0, 64, 0), 16, 8, Collections.emptyList(), enclosedIn(solid)
        );

        assertFalse(holes.isEmpty());
        assertTrue(holes.size() <= 4, "18x18 farm should need at most 4 water holes, got " + holes.size());
        for (BlockPos pos : field) {
            assertTrue(PlantingAlgorithms.isHydratedByHoles(pos, holes),
                    "Every block in 18x18 field must be hydrated: " + pos);
        }
        // Check no two holes are adjacent
        for (int i = 0; i < holes.size(); i++) {
            for (int j = i + 1; j < holes.size(); j++) {
                int chebyshev = Math.max(
                        Math.abs(holes.get(i).getX() - holes.get(j).getX()),
                        Math.abs(holes.get(i).getZ() - holes.get(j).getZ())
                );
                assertTrue(chebyshev >= 8, "Pass 1 holes must respect minSpacing >= 8, got " + chebyshev);
            }
        }
    }

    @Test
    void terracedSlopeNeverPlacesUncontainedWaterHoles() {
        // Regression test for v2.0.3 / v2.2.0: water spills on slopes, cliffs, and terraces.
        // Build a 1-block-wide terrace strip (no side walls) + a 5x5 enclosed plateau.
        List<BlockPos> terraceStrip = flatRect(0, 10, 0, 0, 65);
        List<BlockPos> plateau = flatRect(0, 4, 2, 6, 64);
        List<BlockPos> allTilled = new ArrayList<>();
        allTilled.addAll(terraceStrip);
        allTilled.addAll(plateau);

        // Only interior blocks of plateau have all 4 horizontal neighbors at Y=64
        Set<BlockPos> solid = new HashSet<>(allTilled);
        Predicate<BlockPos> containment = enclosedIn(solid);

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                allTilled, new BlockPos(2, 64, 4), 10, 8, Collections.emptyList(), containment
        );

        assertFalse(holes.isEmpty(), "Plateau interior should still receive a water hole");
        for (BlockPos hole : holes) {
            assertTrue(containment.test(hole), "Water hole placed on uncontained slope/edge: " + hole);
            assertEquals(64, hole.getY(), "No water hole may be placed on uncontained 1-wide terrace strip");
        }
    }

    @Test
    void alreadyHydratedFieldPlacesZeroNewWaterHoles() {
        List<BlockPos> field = flatRect(0, 8, 0, 8, 64);
        List<BlockPos> existingWater = List.of(new BlockPos(4, 64, 4));

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                field, new BlockPos(0, 64, 0), 10, 8, existingWater, pos -> true
        );

        assertTrue(holes.isEmpty(), "Already hydrated field must not place redundant water holes");
    }

    @Test
    void existingWorldWaterAnchorsGridAndEnforcesMinSpacing() {
        List<BlockPos> field = flatRect(0, 16, 0, 8, 64);
        List<BlockPos> existingWater = List.of(new BlockPos(0, 64, 4));

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                field, new BlockPos(8, 64, 4), 10, 8, existingWater, pos -> true
        );

        assertFalse(holes.isEmpty());
        for (BlockPos hole : holes) {
            assertFalse(PlantingAlgorithms.isTooCloseToWater(hole, existingWater, 8),
                    "New hole must not violate minSpacing against existing world water: " + hole);
        }
    }

    @Test
    void pass2RescueHydratesNarrowPocketWithinDistance5To7OfExistingWater() {
        // Existing water at (0, 64, 4) hydrates x in [0..4].
        // Farmland extends to x=6 (distance 6 from existing water -> rejected by Pass 1 minSpacing=8,
        // so Pass 2 rescue must place a hole to guarantee 100% hydration without touching existing water).
        List<BlockPos> field = flatRect(1, 7, 1, 7, 64);
        Set<BlockPos> solid = new HashSet<>(flatRect(0, 8, 0, 8, 64));
        List<BlockPos> existingWater = List.of(new BlockPos(0, 64, 4));

        List<BlockPos> holes = PlantingAlgorithms.calculateOptimalWaterHolesCore(
                field, new BlockPos(6, 64, 4), 5, 8, existingWater, enclosedIn(solid)
        );

        assertFalse(holes.isEmpty(), "Pass 2 rescue must cover dry pocket beyond existing water reach");
        List<BlockPos> allWaters = new ArrayList<>(existingWater);
        allWaters.addAll(holes);
        for (BlockPos pos : field) {
            assertTrue(PlantingAlgorithms.isHydratedByHoles(pos, allWaters),
                    "Pass 2 rescue must leave zero dry farmland: " + pos);
        }
    }

    @Test
    void hydrationAndSpacingRespectVerticalBounds() {
        BlockPos water = new BlockPos(10, 64, 10);
        List<BlockPos> waters = List.of(water);

        // Vanilla hydration: dx<=4, dz<=4, waterY - posY in [0, 1]
        assertTrue(PlantingAlgorithms.isHydratedByHoles(new BlockPos(14, 64, 6), waters));
        assertTrue(PlantingAlgorithms.isHydratedByHoles(new BlockPos(10, 63, 10), waters));
        assertFalse(PlantingAlgorithms.isHydratedByHoles(new BlockPos(15, 64, 10), waters));
        assertFalse(PlantingAlgorithms.isHydratedByHoles(new BlockPos(10, 65, 10), waters));
        assertFalse(PlantingAlgorithms.isHydratedByHoles(new BlockPos(10, 62, 10), waters));

        // Underground cave water (|dy| > 1) must NOT block surface water placement
        assertFalse(PlantingAlgorithms.isTooCloseToWater(new BlockPos(10, 64, 10), List.of(new BlockPos(10, 50, 10)), 8));
        assertTrue(PlantingAlgorithms.isTooCloseToWater(new BlockPos(15, 64, 10), waters, 8));
        assertFalse(PlantingAlgorithms.isTooCloseToWater(new BlockPos(18, 64, 10), waters, 8));
    }

    @Test
    void intercropRowsStrictlyAlternateAcrossNegativeAndPositiveCoords() {
        BlockPos origin = new BlockPos(0, 64, 0);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            boolean alternateOnX = (facing.getAxis() == Direction.Axis.Z);
            for (int c = -10; c <= 10; c++) {
                BlockPos p1 = alternateOnX ? new BlockPos(c, 64, 0) : new BlockPos(0, 64, c);
                BlockPos p2 = alternateOnX ? new BlockPos(c + 1, 64, 0) : new BlockPos(0, 64, c + 1);
                assertNotEquals(
                        PlantingAlgorithms.isMainCropRow(p1, origin, facing),
                        PlantingAlgorithms.isMainCropRow(p2, origin, facing),
                        "Adjacent rows must never share the same crop for facing=" + facing + " at " + c
                );
            }
        }
    }

    @Test
    void deterministicHashAndNoiseStayWithinValidRange() {
        int h1 = PlantingAlgorithms.hashPos(123, -456, 42L);
        int h2 = PlantingAlgorithms.hashPos(123, -456, 42L);
        assertEquals(h1, h2);

        for (int x = -20; x <= 20; x += 5) {
            for (int z = -20; z <= 20; z += 5) {
                float f = PlantingAlgorithms.hash2DFloat(x, z, 99L);
                assertTrue(f >= 0.0f && f <= 1.0f, "hash2DFloat out of [0,1]: " + f);
                float n = PlantingAlgorithms.floraSmoothNoise(x, z, 8.0f, 99L);
                assertTrue(n >= 0.0f && n <= 1.0f, "floraSmoothNoise out of [0,1]: " + n);
            }
        }
    }
}
