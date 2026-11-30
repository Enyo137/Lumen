package org.enyo.lumen.client.crowd;

import java.util.ArrayList;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

public final class CrowdCollisions {

    private static final ClassValue<Boolean> COLLIDABLE = overrides("canBeCollidedWith");

    private static final ClassValue<Boolean> CUSTOM_FILTER = overrides("canCollideWith");

    private static final ArrayList<Entity> CANDIDATES = new ArrayList<>();
    private static ClientLevel level;
    private static boolean built;

    public static long skipped, scanned;

    private static ClassValue<Boolean> overrides(String name) {
        return new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod(name, Entity.class).getDeclaringClass() != Entity.class;
                } catch (NoSuchMethodException e) {
                    return true;
                }
            }
        };
    }

    public static void begin(ClientLevel tickingLevel) {
        level = CrowdOptions.TICK_SHORTCUTS ? tickingLevel : null;
        built = false;
        CANDIDATES.clear();
    }

    public static void end() {
        level = null;
        built = false;
        CANDIDATES.clear();
    }

    public static void added(ClientLevel addedTo, Entity entity) {
        if (built && addedTo == level && COLLIDABLE.get(entity.getClass())) CANDIDATES.add(entity);
    }

    public static int noCollision(Level where, Entity entity, AABB box) {
        if (where != level || level == null || entity == null || CUSTOM_FILTER.get(entity.getClass()) || !level.dragonParts().isEmpty()) return -1;
        if (!built) {
            for (Entity e : level.entitiesForRendering()) if (COLLIDABLE.get(e.getClass())) CANDIDATES.add(e);
            built = true;
        }
        AABB inflated = box.inflate(1.0E-7);
        for (int i = 0, n = CANDIDATES.size(); i < n; i++) {
            Entity c = CANDIDATES.get(i);
            if (c != entity && c.getBoundingBox().intersects(inflated)) { scanned++; return -1; }
        }
        skipped++;

        return where.noBlockCollision(entity, box, false) && where.noBorderCollision(entity, box) ? 1 : 0;
    }

    private CrowdCollisions() {}
}
