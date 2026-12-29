package com.alexxxander.alexafk;

import org.bukkit.Location;

final class CuboidRegion {
    private final String worldName;
    private final int minX;
    private final int maxX;
    private final int minY;
    private final int maxY;
    private final int minZ;
    private final int maxZ;

    CuboidRegion(String worldName, int x1, int x2, int y1, int y2, int z1, int z2) {
        this.worldName = worldName;
        this.minX = Math.min(x1, x2);
        this.maxX = Math.max(x1, x2);
        this.minY = Math.min(y1, y2);
        this.maxY = Math.max(y1, y2);
        this.minZ = Math.min(z1, z2);
        this.maxZ = Math.max(z1, z2);
    }

    boolean contains(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        if (!location.getWorld().getName().equalsIgnoreCase(worldName)) {
            return false;
        }

        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        return x >= minX && x <= maxX
            && y >= minY && y <= maxY
            && z >= minZ && z <= maxZ;
    }

    String worldName() {
        return worldName;
    }

    int minX() {
        return minX;
    }

    int maxX() {
        return maxX;
    }

    int minY() {
        return minY;
    }

    int maxY() {
        return maxY;
    }

    int minZ() {
        return minZ;
    }

    int maxZ() {
        return maxZ;
    }
}
