package ru.mirtime.caseanim.util;

import dev.by1337.bc.animation.AbstractAnimation;
import dev.by1337.bc.particle.ParticleUtil;
import java.util.stream.DoubleStream;
import org.bukkit.Particle;
import org.by1337.blib.geom.Vec3d;
import org.jetbrains.annotations.NotNull;

public final class XParticleUtil extends ParticleUtil {
   public static void spawnRing(@NotNull Vec3d center, @NotNull AbstractAnimation animation, @NotNull Particle particle, double radius, double step) {
      DoubleStream.iterate(0.0, (angle) -> angle < (Math.PI * 2.0), (angle) -> angle + step).forEach((angle) -> {
         double x = center.x + radius * Math.cos(angle);
         double z = center.z + radius * Math.sin(angle);
         animation.spawnParticle(particle, x, center.y, z, 0);
      });
   }
}
