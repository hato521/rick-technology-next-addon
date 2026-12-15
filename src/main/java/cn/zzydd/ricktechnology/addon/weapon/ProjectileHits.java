package cn.zzydd.ricktechnology.addon.weapon;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/** Linked: PortalBullet compares this contact with terrain/portal intersections before dispatching
 * the Forge impact event. The vanilla Level overload selects an entity but returns its feet as
 * the hit location and misses rays starting inside its box. Query the actual target AABB
 * and retain the actual intersection (or the starting point for an overlapping muzzle).
 */
public final class ProjectileHits {
    private ProjectileHits(){}
    /** DecoyShell shares the body contact calculation but never the damage or blast dispatch. */
    public static EntityHitResult find(Level world,Entity projectile,Vec3 start,Vec3 end,AABB query,Predicate<Entity> allowed){
        EntityHitResult nearest=null;double closest=Double.POSITIVE_INFINITY;
        for(Entity candidate:world.getEntities(projectile,query,allowed)){
            AABB box=candidate.getBoundingBox();
            Vec3 point=box.contains(start)?start:box.clip(start,end).orElse(null);
            if(point==null)continue;
            double distance=start.distanceToSqr(point);
            if(distance<closest){nearest=new EntityHitResult(candidate,point);closest=distance;}
        }
        return nearest;
    }
}
