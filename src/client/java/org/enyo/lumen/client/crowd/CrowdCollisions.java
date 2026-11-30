package org.enyo.lumen.client.crowd;

import java.util.ArrayList;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * Exact, faster entity half of the collision test in {@code InterpolationHandler.interpolate}.
 *
 * <p>Every interpolating entity (every other player) asks {@code noCollision} each client tick,
 * and its entity half lists every entity in the sections the box touches only to keep those
 * {@code canBeCollidedWith} the mover: boats, minecarts, shulkers and the like, never players.
 * In a packed crowd of 2,000 players that scan visits thousands of players per player per tick
 * (two thirds of the client tick in the 2k fighting-bot bench, the 1%-low spike every tick).
 *
 * <p>While the client ticks its entities, the entities whose class overrides
 * {@code canBeCollidedWith} (the only ones vanilla's filter can keep) are collected once. If none of
 * them touches the inflated box, vanilla's list would be empty and its answer is "no entity
 * collision"; otherwise vanilla runs. Dragon parts (added by {@code Level.getEntities} outside the
 * section scan) and movers with their own {@code canCollideWith} always take vanilla's path.
 */
public final class CrowdCollisions {
    /** True when the class overrides Entity.canBeCollidedWith (so it may be a hard collider). */
    private static final ClassValue<Boolean> COLLIDABLE = overrides("canBeCollidedWith");
    /** True when the class overrides Entity.canCollideWith (vanilla's filter is then not the one assumed here). */
    private static final ClassValue<Boolean> CUSTOM_FILTER = overrides("canCollideWith");

    private static final ArrayList<Entity> CANDIDATES = new ArrayList<>();
    private static ClientLevel level;
    private static boolean built;

    /** Diagnostics: entity scans skipped / run since start. */
    public static long skipped, scanned;

    private static ClassValue<Boolean> overrides(String name) {
        return new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod(name, Entity.class).getDeclaringClass() != Entity.class;
                } catch (NoSuchMethodException e) {
                    return true; // unknown: take vanilla's path
                }
            }
        };
    }

    /** ClientLevel.tickEntities start. */
    public static void begin(ClientLevel tickingLevel) {
        level = CrowdOptions.TICK_SHORTCUTS ? tickingLevel : null;
        built = false;
        CANDIDATES.clear();
    }

    /** ClientLevel.tickEntities end. */
    public static void end() {
        level = null;
        built = false;
        CANDIDATES.clear();
    }

    /** ClientLevel.addEntity: keeps the candidate list a superset if something joins mid-tick. */
    public static void added(ClientLevel addedTo, Entity entity) {
        if (built && addedTo == level && COLLIDABLE.get(entity.getClass())) CANDIDATES.add(entity);
    }

    /** Level.noCollision(entity, box) as InterpolationHandler.interpolate calls it, or -1 for vanilla. */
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
        // Vanilla's order (CollisionGetter.noCollision(entity, box, false)), with an empty entity half.
        return where.noBlockCollision(entity, box, false) && where.noBorderCollision(entity, box) ? 1 : 0;
    }

    private CrowdCollisions() {}
}
